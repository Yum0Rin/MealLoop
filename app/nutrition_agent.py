"""MealLoop 内置营养估算智能体。

作用：当自动识别把握不足、或用户补记了离线库里没有的食物时，
结合「用户自己的饮食历史 + 健康约束 + 训练日」给出一个更贴近本人的
热量/蛋白质/碳水/脂肪估算，并附一句人话说明。

设计原则：
1. 有网时走火山方舟的免费模型（OpenAI 兼容接口）；没有 key / 超时 / 报错时
   自动退回本地规则，绝不让页面因为智能体挂掉而打不开。
2. Key 不写进代码：优先读环境变量 ARK_API_KEY，其次读 ~/.paseo/volc-ark-apikey.txt。
3. 结果带缓存，同一餐反复打开不会反复请求模型。
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import time
import urllib.error
import urllib.request
from typing import Any, Dict, Iterable, List, Optional

from . import fooddb
from . import netguard

ARK_URL = "https://ark.cn-beijing.volces.com/api/v3/chat/completions"
ARK_MODEL = os.environ.get("MEALLOOP_AGENT_MODEL", "doubao-seed-2-1-lite-260915")
ARK_KEY_FILE = os.path.join(os.path.expanduser("~"), ".paseo", "volc-ark-apikey.txt")
CACHE_FILE = os.path.join(os.path.dirname(os.path.dirname(__file__)), "agent_cache.json")
CACHE_VERSION = 4
LLM_TIMEOUT = float(os.environ.get("MEALLOOP_AGENT_TIMEOUT", "9"))

SYSTEM_PROMPT = """你是 MealLoop 里的营养估算助手，服务对象是中国的大学生和年轻上班族。
你的任务不是做营养科普，而是在系统识别不确定时，结合这个用户过去吃过什么、怎么吃，
给出一个“最像他本人这一餐”的估算值。

规则：
- 只输出 JSON，不要 Markdown，不要解释。
- 热量单位 kcal，蛋白质/碳水/脂肪单位克。
- 以用户给出的份量为准；没写份量就按中国常见一份估算。
- 优先参考用户历史里同名或同类食物的实际记录；没有历史再用通用常识。
- 健康约束 low_fat 适当下调脂肪，low_sugar 适当下调碳水，muscle 或训练日适当上调蛋白质。
- note 用一句自然中文（不超过 45 个字），像产品经理写提示，不要用“智能体/AI/算法”自称。
- basis 最多两条，每条不超过 18 个字，写清楚依据（例如“按你上次 12 个饺子”）。
- confidence 是 0 到 1 的小数，只在证据够时给高分。

输出格式：
{"calories": 0, "protein": 0.0, "carbs": 0.0, "fats": 0.0,
 "confidence": 0.0, "note": "", "basis": ["", ""], "reuse_habit": false}"""

NEXT_SYSTEM_PROMPT = """你是 MealLoop 里的下一餐助手，服务对象是中国的大学生和年轻上班族。
你要根据这个用户今天已经吃了什么、平时常吃什么、有没有健康约束、是不是训练日，
给出一句具体、能直接照做的下一餐建议。

规则：
- 只输出 JSON，不要 Markdown，不要解释。
- text 控制在 40 个汉字以内，写清楚吃什么、大概多少，不要空话。
- 优先顺着用户平时的吃法给建议，不要突然推荐他从不吃的东西。
- 蛋白质不够就点名补蛋白质；主食超了就建议减主食；训练日可以多一点碳水和蛋白。
- 不要用“智能体 / AI / 算法 / 数据表明”这类词，像朋友提醒一句。
- basis 最多两条，每条不超过 14 个字。

输出格式：
{"text": "", "basis": ["", ""]}"""

TREND_SYSTEM_PROMPT = """你是 MealLoop 里的趋势分析助手，服务对象是中国的大学生和年轻上班族。
用户会给你最近几天的 QER 分数（质量/能量/节律，各 100 分），你要给一句趋势复盘。

规则：
- 只输出 JSON，不要 Markdown，不要解释。
- summary：70 个汉字以内。先说整体在什么水平，再说在变好还是变差（比前一周期的同段自己比），
  最后给一条能照做的建议；数据平稳就肯定一句，不要硬找问题。
- weakest：从 质量 / 能量 / 节律 里选一个当前最弱、最值得先改的，只写这两个字。
- 不要用“智能体 / AI / 算法 / 数据表明”这类词，像朋友提醒一句。
- 只依据给出的分数，不要编造具体吃了什么。

输出格式：
{"summary": "", "weakest": ""}"""

INSIGHT_SYSTEM_PROMPT = """你是 MealLoop 里的今日饮食分析助手，服务对象是中国的大学生和年轻上班族。
用户今天已经吃完了，你要像朋友复盘一样给两段简短分析，不做诊断、不吓人。

规则：
- 只输出 JSON，不要 Markdown，不要解释。
- structure：饮食结构分析，60 个汉字以内。先说今天的结构怎么样（蛋白/碳水/脂肪相对目标），
  再给一条能照做的调整建议；都达标就肯定一句，不要硬找问题。
- timing：用餐时间与频率分析，60 个汉字以内。看餐数、两餐间隔、最后一餐时间，
  指出一个值得注意的点（间隔太长/吃得太晚/餐数偏少），没有就说节奏不错。
- 结合健康约束和训练日说话；不要用“智能体 / AI / 算法 / 数据表明”这类词。
- 只依据给出的记录，没记上的餐次不要当成没吃。

输出格式：
{"structure": "", "timing": ""}"""


# ---------------------------------------------------------------- 缓存

_cache: Dict[str, dict] = {}
_cache_loaded = False


def _load_cache() -> None:
    global _cache_loaded
    if _cache_loaded:
        return
    _cache_loaded = True
    try:
        with open(CACHE_FILE, "r", encoding="utf-8") as f:
            data = json.load(f)
        if isinstance(data, dict) and data.get("version") == CACHE_VERSION:
            _cache.update(data.get("items") or {})
    except (OSError, ValueError):
        pass


def _save_cache() -> None:
    try:
        with open(CACHE_FILE, "w", encoding="utf-8") as f:
            json.dump({"version": CACHE_VERSION, "items": _cache}, f, ensure_ascii=False)
    except OSError:
        pass


def _cache_key(*parts: Any) -> str:
    raw = "|".join(str(p) for p in parts)
    return hashlib.sha1(raw.encode("utf-8")).hexdigest()[:16]


# ---------------------------------------------------------------- 模型接入

def _api_key() -> Optional[str]:
    key = (os.environ.get("ARK_API_KEY") or "").strip()
    if key:
        return key
    # 交付包里会附一份 ark_key.txt（只在打包时放入，源码树里没有），让拿到包的人直接能用模型；
    # 删掉它或换自己的 key 都行，删掉后全部走本地规则，功能不受影响。
    packaged_key = os.path.join(os.path.dirname(os.path.dirname(__file__)), "ark_key.txt")
    for path in (packaged_key, ARK_KEY_FILE):
        try:
            with open(path, "r", encoding="utf-8") as f:
                key = f.read().strip()
            if key:
                return key
        except OSError:
            continue
    return None


def _call_llm(payload: dict, kind: str = "meal") -> Optional[dict]:
    key = _api_key()
    if not key:
        netguard.raise_if_strict("模型未配置：服务器上没有 ARK_API_KEY")
        return None
    system = SYSTEM_PROMPT
    if kind == "items":
        system += (
            '\n这次要输出的是食材数组：{"estimates":[{"name":"","portion":"",'
            '"calories":0,"protein":0.0,"carbs":0.0,"fats":0.0}],"note":""}'
        )
    elif kind == "next":
        system = NEXT_SYSTEM_PROMPT
    elif kind == "insight":
        system = INSIGHT_SYSTEM_PROMPT
    elif kind == "trend":
        system = TREND_SYSTEM_PROMPT
    elif kind == "ask":
        from .ask_agent import ASK_SYSTEM_PROMPT as _p
        system = _p
    elif kind == "plan":
        from .ask_agent import PLAN_SYSTEM_PROMPT as _p
        system = _p
    elif kind == "log":
        from .ask_agent import LOG_SYSTEM_PROMPT as _p
        system = _p
    body = {
        "model": ARK_MODEL,
        "temperature": 0.2,
        "max_tokens": 500,
        # 关掉思考链，2 秒左右就能出结果；开着头像要几十秒，页面等不起。
        "thinking": {"type": "disabled"},
        "messages": [
            {"role": "system", "content": system},
            {"role": "user", "content": json.dumps(payload, ensure_ascii=False)},
        ],
    }
    req = urllib.request.Request(
        ARK_URL,
        data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
        headers={
            "Authorization": "Bearer " + key,
            "Content-Type": "application/json",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=LLM_TIMEOUT) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        text = data["choices"][0]["message"]["content"]
        parsed = _parse_json(text)
        if kind == "items":
            return _clean_items(parsed)
        if kind == "next":
            return _clean_next(parsed)
        if kind == "insight":
            return _clean_insight(parsed)
        if kind == "trend":
            return _clean_trend(parsed)
        if kind == "ask":
            from .ask_agent import _clean_ask
            return _clean_ask(parsed)
        if kind == "plan":
            from .ask_agent import _clean_plan
            return _clean_plan(parsed, float(payload.get("体重kg") or 65))
        if kind == "log":
            from .ask_agent import _clean_log
            return _clean_log(parsed, str(payload.get("现在时间") or "12:00"))
        return _clean(parsed)
    except (urllib.error.URLError, urllib.error.HTTPError, KeyError, ValueError, OSError) as exc:
        netguard.raise_if_strict("模型服务暂时不可用：%s" % type(exc).__name__)
        return None


def _parse_json(text: str) -> dict:
    text = (text or "").strip()
    text = re.sub(r"^```(?:json)?|```$", "", text, flags=re.MULTILINE).strip()
    start, end = text.find("{"), text.rfind("}")
    if start < 0 or end <= start:
        raise ValueError("no json")
    return json.loads(text[start:end + 1])


def _clean(raw: dict) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    try:
        calories = int(round(float(raw.get("calories", 0))))
        protein = round(float(raw.get("protein", 0)), 1)
        carbs = round(float(raw.get("carbs", 0)), 1)
        fats = round(float(raw.get("fats", 0)), 1)
    except (TypeError, ValueError):
        return None
    if not (0 <= calories <= 3000) or not (0 <= protein <= 300):
        return None
    note = str(raw.get("note") or "").strip()[:80]
    basis_raw = raw.get("basis") or []
    basis = [str(b).strip()[:40] for b in basis_raw if str(b).strip()][:2] if isinstance(basis_raw, list) else []
    confidence = raw.get("confidence", 0.6)
    try:
        confidence = max(0.0, min(1.0, float(confidence)))
    except (TypeError, ValueError):
        confidence = 0.6
    if not note:
        note = "按你过去的吃法估的，改一下更准。"
    return {
        "calories": calories,
        "protein": protein,
        "carbs": carbs,
        "fats": fats,
        "confidence": round(confidence, 2),
        "note": note,
        "basis": basis,
        "reuse_habit": bool(raw.get("reuse_habit")),
        "source": "model",
    }


def _clean_items(raw: dict) -> Optional[dict]:
    if not isinstance(raw, dict) or not isinstance(raw.get("estimates"), list):
        return None
    out = []
    for item in raw["estimates"]:
        if not isinstance(item, dict):
            continue
        try:
            out.append({
                "name": str(item.get("name") or "").strip(),
                "portion": str(item.get("portion") or "").strip(),
                "calories": int(round(float(item.get("calories", 0)))),
                "protein": round(float(item.get("protein", 0)), 1),
                "carbs": round(float(item.get("carbs", 0)), 1),
                "fats": round(float(item.get("fats", 0)), 1),
            })
        except (TypeError, ValueError):
            continue
    if not out:
        return None
    return {
        "estimates": out,
        "note": str(raw.get("note") or "按你的习惯估的。").strip()[:80],
        "source": "model",
    }


def _clean_next(raw: dict) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    text = str(raw.get("text") or "").strip()
    if not text:
        return None
    basis = [str(b).strip()[:40] for b in (raw.get("basis") or []) if str(b).strip()][:2]
    return {"text": text[:80], "basis": basis, "source": "model"}


def _clean_insight(raw: dict) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    structure = str(raw.get("structure") or "").strip()
    timing = str(raw.get("timing") or "").strip()
    if not structure and not timing:
        return None
    return {"structure": structure[:120], "timing": timing[:120], "source": "model"}


def _clean_trend(raw: dict) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    summary = str(raw.get("summary") or "").strip()
    if not summary:
        return None
    weakest = str(raw.get("weakest") or "").strip()
    if weakest not in ("质量", "能量", "节律"):
        weakest = ""
    return {"summary": summary[:160], "weakest": weakest, "source": "model"}


# ---------------------------------------------------------------- 本地规则兜底

def _history_payload(history: Iterable[dict]) -> List[dict]:
    out = []
    for row in list(history)[:12]:
        if not row:
            continue
        out.append({
            "title": row.get("title", ""),
            "source": row.get("source", ""),
            "calories": row.get("calories", 0),
            "protein": row.get("protein", 0),
            "carbs": row.get("carbs", 0),
            "fats": row.get("fats", 0),
            "status": row.get("status", "auto"),
        })
    return out


def _density_from_history(history: List[dict]) -> Optional[dict]:
    """从用户自己记录过的餐里算平均营养密度（每 100 kcal 的宏量克数）。"""
    total_cal = sum(float(h.get("calories") or 0) for h in history)
    if total_cal < 200:
        return None
    return {
        "protein": sum(float(h.get("protein") or 0) for h in history) / total_cal,
        "carbs": sum(float(h.get("carbs") or 0) for h in history) / total_cal,
        "fats": sum(float(h.get("fats") or 0) for h in history) / total_cal,
    }


def _find_similar(title: str, history: List[dict]) -> Optional[dict]:
    title = (title or "").strip()
    if not title:
        return None
    for row in history:
        other = (row.get("title") or "").strip()
        if not other:
            continue
        if other == title or other in title or title in other:
            return row
        common = len(set(title) & set(other))
        if common >= max(2, min(len(title), len(other)) - 1):
            return row
    return None


def _constraint_adjust(macros: dict, user: dict) -> dict:
    constraint = (user.get("health_constraint") or "none").lower()
    training = int(user.get("training_day") or 0)
    protein, carbs, fats = macros["protein"], macros["carbs"], macros["fats"]
    if constraint == "low_fat":
        fats *= 0.82
    elif constraint == "low_sugar":
        carbs *= 0.85
    elif constraint == "muscle" or training:
        protein *= 1.12
    return {
        "calories": int(round(protein * 4 + carbs * 4 + fats * 9)),
        "protein": round(protein, 1),
        "carbs": round(carbs, 1),
        "fats": round(fats, 1),
    }


def _rule_estimate_meal(title: str, portion: str, history: List[dict], user: dict) -> dict:
    similar = _find_similar(title, history)
    basis: List[str] = []
    if similar and float(similar.get("calories") or 0) > 0:
        # 同名/同类的上一餐，就是最贴本人的参照。份量按那一餐原样复用，
        # 不再拿“个/份”这种没有食物上下文的单位去乘，避免把 12 个饺子算成两份。
        macros = {
            "protein": round(float(similar.get("protein") or 0), 1),
            "carbs": round(float(similar.get("carbs") or 0), 1),
            "fats": round(float(similar.get("fats") or 0), 1),
        }
        macros["calories"] = int(round(float(similar.get("calories") or 0)))
        basis.append("按你上次吃的「" + (similar.get("title") or title)[:12] + "」")
        reuse = True
    else:
        matched = fooddb.match(title, portion or None, allow_online=False)
        if matched.get("matched"):
            macros = {
                "calories": matched["calories"],
                "protein": matched["protein"],
                "carbs": matched["carbs"],
                "fats": matched["fats"],
            }
            basis.append("按离线食物库的常见份量")
            reuse = False
        else:
            density = _density_from_history(history)
            grams = fooddb.parse_grams(portion) if portion else None
            calories = int(round(150.0 * (grams or 200) / 100))
            if density:
                macros = {
                    "calories": calories,
                    "protein": round(calories * density["protein"], 1),
                    "carbs": round(calories * density["carbs"], 1),
                    "fats": round(calories * density["fats"], 1),
                }
                basis.append("按你最近几餐的平均结构")
            else:
                macros = {
                    "calories": calories,
                    "protein": round(calories * 0.06, 1),
                    "carbs": round(calories * 0.12, 1),
                    "fats": round(calories * 0.05, 1),
                }
                basis.append("按常见一份粗估")
            reuse = False
    adjusted = _constraint_adjust(macros, user)
    if adjusted["calories"] != macros["calories"]:
        basis.append("已按你的健康偏好微调")
    note = "先按" + (basis[0].replace("按", "") if basis else "常见份量") + "估的，改一下更准。"
    return {
        "calories": adjusted["calories"],
        "protein": adjusted["protein"],
        "carbs": adjusted["carbs"],
        "fats": adjusted["fats"],
        "confidence": 0.55 if reuse else 0.45,
        "note": note,
        "basis": basis[:2],
        "reuse_habit": reuse,
        "source": "rule",
    }


# ---------------------------------------------------------------- 对外接口

def estimate_meal(
    meal: dict,
    history: Optional[List[dict]] = None,
    user: Optional[dict] = None,
    use_model: bool = True,
) -> dict:
    """估算一餐。meal 是 db 里的行（dict），history 是同用户最近几餐。"""
    history = history or []
    user = user or {}
    title = (meal.get("title") or "").strip()
    portion = ""
    items = meal.get("items") or []
    if isinstance(items, str):
        try:
            items = json.loads(items)
        except ValueError:
            items = []
    if len(items) == 1 and isinstance(items[0], dict):
        portion = items[0].get("portion") or ""

    hist_payload = _history_payload(history)
    key = _cache_key(
        "meal", title, portion, user.get("health_constraint"),
        user.get("training_day"), [h["title"] for h in hist_payload[:3]],
    )
    _load_cache()
    if key in _cache and netguard.cache_usable(_cache[key]):
        return dict(_cache[key])

    result = None
    if use_model:
        payload = {
            "场景": "一餐的自动识别把握不足，需要估算",
            "这一餐": {
                "名称": title,
                "份量": portion,
                "来源": meal.get("source") or "",
                "质地": meal.get("texture") or "solid",
                "当前识别置信度": meal.get("confidence"),
                "当前系统估算": {
                    "calories": meal.get("calories"),
                    "protein": meal.get("protein"),
                    "carbs": meal.get("carbs"),
                    "fats": meal.get("fats"),
                },
                "食材明细": items,
            },
            "用户": {
                "目标": user.get("goal") or "",
                "健康约束": user.get("health_constraint") or "none",
                "训练日": bool(user.get("training_day")),
                "常见就餐来源": user.get("food_sources") or "",
            },
            "最近吃过": hist_payload,
        }
        result = _call_llm(payload)
    if result is None:
        netguard.raise_if_strict("营养估算模型暂时不可用")
        result = _rule_estimate_meal(title, portion, hist_payload, user)
    _cache[key] = result
    _save_cache()
    return dict(result)


def estimate_items(
    items: List[dict],
    history: Optional[List[dict]] = None,
    user: Optional[dict] = None,
    use_model: bool = True,
) -> dict:
    """估算一组食材里离线库不认识的部分。返回每项估算与一句说明。"""
    history = history or []
    user = user or {}
    names = []
    for item in items:
        name = (item or {}).get("name") or ""
        portion = (item or {}).get("portion") or ""
        known = fooddb.lookup(name) if name else None
        if name and not known:
            names.append({"name": name, "portion": portion})

    if not names:
        return {"estimates": [], "note": "", "source": "none"}

    hist_payload = _history_payload(history)
    key = _cache_key("items", [(n["name"], n["portion"]) for n in names],
                     user.get("health_constraint"), [h["title"] for h in hist_payload[:3]])
    _load_cache()
    if key in _cache and netguard.cache_usable(_cache[key]):
        return dict(_cache[key])

    result = None
    if use_model:
        payload = {
            "场景": "用户补记了食物，离线库里没有，需要按他的习惯估算每一项",
            "待估算": names,
            "用户": {
                "健康约束": user.get("health_constraint") or "none",
                "训练日": bool(user.get("training_day")),
            },
            "最近吃过": hist_payload,
            "输出要求": "在给定 JSON 基础上，把 estimates 填成与待估算同长度的数组，每项包含 name/portion/calories/protein/carbs/fats。",
        }
        result = _call_llm(payload, kind="items")
    if result is None:
        netguard.raise_if_strict("食材估算模型暂时不可用")
        out = []
        for n in names:
            grams = fooddb.parse_grams(n.get("portion")) or 200
            out.append({
                "name": n["name"],
                "portion": n.get("portion") or "",
                "calories": int(round(150 * grams / 100)),
                "protein": round(6 * grams / 100, 1),
                "carbs": round(18 * grams / 100, 1),
                "fats": round(5 * grams / 100, 1),
            })
        result = {
            "estimates": out,
            "note": "这几样离线库里没有，先按常见一份估的。",
            "source": "rule",
        }
    _cache[key] = result
    _save_cache()
    return dict(result)


def compute_items_with_agent(
    items: List[dict],
    history: Optional[List[dict]] = None,
    user: Optional[dict] = None,
    use_model: bool = True,
) -> dict:
    """离线库能认的照常算，认不出的交给智能体按用户习惯估。"""
    history = history or []
    user = user or {}
    total = {"calories": 0, "protein": 0.0, "carbs": 0.0, "fats": 0.0}
    known: List[str] = []
    unknown: List[str] = []
    grams_total = 0.0
    agent_used = False

    unknown_items: List[dict] = []
    for item in items or []:
        name = (item or {}).get("name") or ""
        portion = (item or {}).get("portion") or ""
        result = fooddb.match(name, portion or None, allow_online=False)
        if result.get("matched"):
            known.append(result["food"])
            grams_total += float(result["grams"] or 0)
            total["calories"] += result["calories"]
            total["protein"] += result["protein"]
            total["carbs"] += result["carbs"]
            total["fats"] += result["fats"]
        else:
            unknown.append(name)
            unknown_items.append({"name": name, "portion": portion})

    note = ""
    if unknown_items:
        est = estimate_items(unknown_items, history, user, use_model=use_model)
        agent_used = est.get("source") == "model"
        by_name = {e.get("name"): e for e in est.get("estimates") or []}
        for item in unknown_items:
            e = by_name.get(item["name"])
            if not e:
                grams = fooddb.parse_grams(item.get("portion")) or fooddb.GENERIC["serving_g"]
                grams_total += grams
                e = {
                    "calories": int(round(fooddb.GENERIC["kcal"] * grams / 100)),
                    "protein": round(fooddb.GENERIC["p"] * grams / 100, 1),
                    "carbs": round(fooddb.GENERIC["c"] * grams / 100, 1),
                    "fats": round(fooddb.GENERIC["f"] * grams / 100, 1),
                }
            total["calories"] += e.get("calories", 0)
            total["protein"] += e.get("protein", 0)
            total["carbs"] += e.get("carbs", 0)
            total["fats"] += e.get("fats", 0)
        note = est.get("note") or ""

    return {
        "matched": bool(known),
        "source": "mixed" if unknown and known else ("agent" if unknown else "offline"),
        "grams": round(grams_total),
        "calories": int(round(total["calories"])),
        "protein": round(total["protein"], 1),
        "carbs": round(total["carbs"], 1),
        "fats": round(total["fats"], 1),
        "known": known,
        "unknown": unknown,
        "note": note,
        "agent_used": agent_used,
    }


def summary_note(result: dict) -> str:
    """给接口返回一句人话说明，避免前端自己拼。"""
    if result.get("note"):
        return result["note"]
    if not result.get("matched"):
        return "离线库里没有这个食物，营养值先保留原估算；需要的话可以单击手动填。"
    base = f"已按 {result['grams']}g 重算。"
    if result.get("unknown"):
        names = "、".join(result["unknown"][:2])
        base += f"其中「{names}」按你的习惯估的。"
    return base


def _favorite_protein(history: List[dict]) -> str:
    keywords = ["鸡胸", "鸡蛋", "酸奶", "豆腐", "牛肉", "鱼", "虾", "牛奶", "豆浆"]
    counts = {k: 0 for k in keywords}
    for row in history:
        title = row.get("title") or ""
        for k in keywords:
            if k in title:
                counts[k] += 1
    best = max(counts, key=counts.get)
    if counts[best] > 0:
        return {
            "鸡胸": "鸡胸肉或即食鸡胸",
            "鸡蛋": "两个水煮蛋",
            "酸奶": "一杯无糖酸奶",
            "豆腐": "一份豆腐",
            "牛肉": "一份瘦牛肉",
            "鱼": "一份鱼",
            "虾": "一份虾",
            "牛奶": "一杯牛奶",
            "豆浆": "一杯无糖豆浆",
        }[best]
    return "无糖酸奶或两个鸡蛋"


def _rule_next(today_meals: List[dict], history: List[dict], user: dict, summary: dict, fallback: str) -> str:
    totals = summary.get("totals") or {}
    targets = summary.get("targets") or {}
    protein = float(totals.get("protein") or 0)
    target_p = float(targets.get("protein") or 60)
    calories = float(totals.get("calories") or 0)
    target_cal = float(targets.get("calories") or 1800)
    training = bool(user.get("training_day"))
    gap = target_p - protein
    if gap >= 18:
        return "下一餐补 " + str(int(round(gap))) + "g 蛋白，配" + _favorite_protein(history) + "，主食减半。"
    if calories > target_cal * 1.05:
        return "下一餐清淡点，先吃蛋白质和蔬菜，主食减半。"
    if training:
        return "训练后补 25–30g 蛋白，配一份主食和蔬菜。"
    if fallback:
        return fallback
    return "下一餐正常吃，先把蛋白质和蔬菜吃够。"


def next_meal_suggestion(
    today_meals: List[dict],
    history: Optional[List[dict]] = None,
    user: Optional[dict] = None,
    summary: Optional[dict] = None,
    fallback: str = "",
    use_model: bool = True,
) -> dict:
    """按用户今天吃了什么、平时常吃什么，给一句下一餐建议。"""
    history = history or []
    user = user or {}
    summary = summary or {}
    hist_payload = _history_payload(history)
    key = _cache_key(
        "next",
        [(m.get("title"), m.get("calories"), m.get("protein")) for m in today_meals],
        (summary.get("totals") or {}).get("calories"),
        (summary.get("totals") or {}).get("protein"),
        user.get("health_constraint"), user.get("training_day"),
        [h["title"] for h in hist_payload[:3]],
    )
    _load_cache()
    if key in _cache and netguard.cache_usable(_cache[key]):
        return dict(_cache[key])

    result = None
    if use_model:
        payload = {
            "场景": "给这个用户一句下一餐建议",
            "今天已经吃了": [
                {
                    "名称": m.get("title"),
                    "时间": (m.get("eaten_at") or "")[-5:],
                    "热量": m.get("calories"),
                    "蛋白质": m.get("protein"),
                    "碳水": m.get("carbs"),
                    "脂肪": m.get("fats"),
                    "来源": m.get("source"),
                }
                for m in today_meals
            ],
            "今天的总量": summary.get("totals") or {},
            "今天的目标": summary.get("targets") or {},
            "用户": {
                "目标": user.get("goal") or "",
                "健康约束": user.get("health_constraint") or "none",
                "训练日": bool(user.get("training_day")),
                "常见就餐来源": user.get("food_sources") or "",
                "平时在哪吃": user.get("dining_scene") or "",
            },
            "最近吃过": hist_payload[:8],
        }
        result = _call_llm(payload, kind="next")
    if result is None:
        netguard.raise_if_strict("下一餐建议模型暂时不可用")
        text = _rule_next(today_meals, history, user, summary, fallback)
        basis = []
        if hist_payload:
            basis.append("按你最近吃过的")
        result = {"text": text, "basis": basis[:2], "source": "rule"}
    _cache[key] = result
    _save_cache()
    return dict(result)


def _rule_insight(today_meals: List[dict], user: dict, summary: dict, rhythm: dict) -> dict:
    totals = summary.get("totals") or {}
    targets = summary.get("targets") or {}
    p = float(totals.get("protein") or 0)
    tp = float(targets.get("protein") or 60)
    c = float(totals.get("carbs") or 0)
    tc = float(targets.get("carbs") or 200)
    f = float(totals.get("fats") or 0)
    tf = float(targets.get("fats") or 60)
    parts = []
    if p < tp * 0.85:
        parts.append("蛋白还差 " + str(int(round(tp - p))) + "g，下一餐优先补" + _favorite_protein(today_meals))
    if c > tc * 1.1:
        parts.append("碳水超出 " + str(int(round(c - tc))) + "g，下一餐主食减半")
    if f > tf * 1.15:
        parts.append("脂肪偏高，下一餐避开油炸")
    structure = "；".join(parts) + "。" if parts else "蛋白、碳水、脂肪都在目标附近，结构不错，保持就好。"

    count = int(rhythm.get("count") or 0)
    timing_parts = ["今天记到 " + str(count) + " 餐"]
    gap = rhythm.get("longest_gap") or "—"
    if gap != "—":
        timing_parts.append("最长间隔 " + gap)
    if rhythm.get("late"):
        timing_parts.append("最后一餐偏晚，尽量 21 点前吃完")
    elif count <= 2:
        timing_parts.append("餐数偏少，间隔容易拉长，中间可以加一顿小餐")
    else:
        timing_parts.append("节奏不错")
    timing = "，".join(timing_parts) + "。"
    return {"structure": structure, "timing": timing, "source": "rule"}


def daily_insight(
    today_meals: List[dict],
    history: Optional[List[dict]] = None,
    user: Optional[dict] = None,
    summary: Optional[dict] = None,
    rhythm: Optional[dict] = None,
    use_model: bool = True,
) -> dict:
    """今日饮食复盘：结构 + 时间频率两段分析。模型不可用时走规则。"""
    history = history or []
    user = user or {}
    summary = summary or {}
    rhythm = rhythm or {}
    if not today_meals:
        return {
            "structure": "今天还没有记录，吃完第一餐后这里会有分析。",
            "timing": "还没有用餐记录。",
            "source": "rule",
        }
    hist_payload = _history_payload(history)
    key = _cache_key(
        "insight",
        [(m.get("title"), m.get("calories"), m.get("time")) for m in today_meals],
        (summary.get("totals") or {}).get("calories"),
        (summary.get("totals") or {}).get("protein"),
        user.get("health_constraint"), user.get("training_day"),
        rhythm.get("count"), rhythm.get("longest_gap"), rhythm.get("late"),
    )
    _load_cache()
    if key in _cache and netguard.cache_usable(_cache[key]):
        return dict(_cache[key])

    result = None
    if use_model:
        payload = {
            "场景": "今天吃完了，给一段今日饮食复盘",
            "今天吃了": [
                {
                    "名称": m.get("title"),
                    "时间": m.get("time"),
                    "餐次": m.get("meal_type"),
                    "热量": m.get("calories"),
                    "蛋白质": m.get("protein"),
                    "碳水": m.get("carbs"),
                    "脂肪": m.get("fats"),
                    "来源": m.get("source"),
                }
                for m in today_meals
            ],
            "今天总量": summary.get("totals") or {},
            "今天目标": summary.get("targets") or {},
            "用餐节奏": rhythm,
            "用户": {
                "健康约束": user.get("health_constraint") or "none",
                "训练日": bool(user.get("training_day")),
                "吃饭节奏偏好": user.get("meal_rhythm") or "regular",
            },
            "最近吃过": hist_payload[:8],
        }
        result = _call_llm(payload, kind="insight")
    if result is None:
        netguard.raise_if_strict("今日分析模型暂时不可用")
        result = _rule_insight(today_meals, user, summary, rhythm)
    _cache[key] = result
    _save_cache()
    return dict(result)


def _rule_trend(week: List[dict], days: int) -> dict:
    n = len(week)
    if n == 0:
        return {"summary": "还没有足够的数据，先记几天再看趋势。", "weakest": "", "source": "rule"}
    avg = {"q": 0.0, "e": 0.0, "r": 0.0}
    for row in week:
        for k in avg:
            avg[k] += float(row.get(k) or 0)
    for k in avg:
        avg[k] /= n
    names = {"q": "质量", "e": "能量", "r": "节律"}
    weakest_key = min(avg, key=lambda k: avg[k])
    overall = (avg["q"] + avg["e"] + avg["r"]) / 3.0

    half = max(1, n // 2)
    first = week[:half]
    second = week[half:] or week[-half:]
    def mean(rows):
        if not rows:
            return 0.0
        return sum((float(r.get("q") or 0) + float(r.get("e") or 0) + float(r.get("r") or 0)) / 3.0 for r in rows) / len(rows)
    delta = mean(second) - mean(first)

    if delta >= 3:
        move = "比前面几天在变好"
    elif delta <= -3:
        move = "比前面几天有点下滑"
    else:
        move = "这几天基本平稳"

    level = "整体不错" if overall >= 80 else ("中规中矩" if overall >= 65 else "还有不少可改的空间")
    tips = {
        "质量": "先把每餐的蛋白质和蔬菜吃够。",
        "能量": "主食按半碗到一碗控制，别一顿顶两顿。",
        "节律": "两餐间隔尽量别超过 5 小时，晚饭别太晚。",
    }
    summary = "%s，%s；%s 最弱，%s" % (level, move, names[weakest_key], tips[names[weakest_key]])
    return {"summary": summary, "weakest": names[weakest_key], "source": "rule"}


def trend_insight(week: List[dict], days: int = 7, user: Optional[dict] = None,
                  use_model: bool = True) -> dict:
    """最近 N 天的 QER 趋势复盘：一句话结论 + 最弱一环。"""
    user = user or {}
    week = week or []
    key = _cache_key("trend", days,
                     [(r.get("date") or r.get("label"), r.get("q"), r.get("e"), r.get("r")) for r in week])
    _load_cache()
    if key in _cache and netguard.cache_usable(_cache[key]):
        return dict(_cache[key])

    result = None
    if use_model and week:
        payload = {
            "场景": "看最近几天的餐次评分趋势，给一句复盘",
            "天数": days,
            "每天": [
                {"日期": r.get("label") or r.get("date"),
                 "质量": r.get("q"), "能量": r.get("e"), "节律": r.get("r")}
                for r in week
            ],
            "用户": {
                "健康约束": user.get("health_constraint") or "none",
                "训练日": bool(user.get("training_day")),
            },
        }
        result = _call_llm(payload, kind="trend")
    if result is None:
        netguard.raise_if_strict("趋势复盘模型暂时不可用")
        result = _rule_trend(week, days)
    _cache[key] = result
    _save_cache()
    return dict(result)

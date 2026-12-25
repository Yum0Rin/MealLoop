"""数据问答与计划文本解析。复用 nutrition_agent 的模型通道与缓存。"""

import re
from typing import Optional

from . import netguard
from .nutrition_agent import _cache, _cache_key, _call_llm, _load_cache, _save_cache
from .qer import RUBRIC_CN, TARGET_KCAL

ASK_SYSTEM_PROMPT = """你是 MealLoop 里的数据问答助手，服务对象是中国的大学生和年轻上班族。
用户会问关于自己饮食记录的问题，你只能根据给的数据回答，不要编造。

规则：
- 只输出 JSON，不要 Markdown：{"answer": ""}
- 数据只覆盖「数据范围」写的天数；不足就说「我这边只有近 N 天」，不要说「没记到」之后又给别的数字。
- 你不能替用户记录、修改或删除任何东西。用户说「帮我记一笔」「补一餐」「我刚吃了…」时，
  不要答应「好的我帮你记」，直接告诉他：今日页「今天吃了什么 → 手动补一餐」。
- 100 个汉字以内，先给结论，再给数字。
- 数据里完全没有的，直说「这个我这边没记到」。
- 不做诊断、不给医疗建议。
- 不要自称智能体/AI/算法，像朋友说话。

QER 评分只能按「评分标准」里那份口径讲：Q=质量、E=能量、R=节律。
不要给它们换名字（R 不是饱腹感、E 不是均衡度），也不要临时编公式。
用户追问「为什么是这个分不是那个分」时，先接上「最近对话」里提到的那天，再按那天的实际数字拆。"""

QER_RUBRIC = RUBRIC_CN
# 口径变了要让旧的问答缓存全部失效，否则「QER 是啥」还会回出老那份错答案。
ASK_KB_VERSION = "qer-action-2026-12-13b"


PLAN_SYSTEM_PROMPT = """你是把自然语言饮食计划转成结构化计划的助手。
用户会给一段健身或饮食计划，你要抽成一周期安排。

只输出 JSON：
{"mode": "training_rest" 或 "cycle",
 "week": ["train","rest", ... 共 7 个，周一在前],
 "days": {"train": {"calories": 0, "protein": 0, "carbs": 0, "fats": 0}, "rest": {"...": 0}},
 "name": "不超过 10 个字的预设名",
 "summary": "一句中文说明，60 字以内"}

规则：
- week 必须 7 项，从周一到周日。
- training_rest 只用 train/rest；cycle 只用 high/mid/low，days 里三档都要有。
- 缺的数值按常见比例补：蛋白约 1.6g/kg 体重，脂肪补足剩余热量。
- 数值单位：热量 kcal，其余克。
- 只输出 JSON。"""


def _clean_ask(raw: dict) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    ans = str(raw.get("answer") or "").strip()
    if not ans:
        return None
    return {"answer": ans[:200], "source": "model"}


def _clean_plan(raw: dict, weight: float) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    mode = str(raw.get("mode") or "").strip()
    if mode not in ("training_rest", "cycle"):
        return None
    allowed = {"train", "rest"} if mode == "training_rest" else {"high", "mid", "low"}
    week = raw.get("week") or []
    if not isinstance(week, list) or len(week) != 7:
        return None
    week = [str(x).strip() for x in week]
    if any(x not in allowed for x in week):
        return None
    days_in = raw.get("days") or {}
    if not isinstance(days_in, dict):
        return None
    days = {}
    for key in allowed:
        d = days_in.get(key) or {}
        if not isinstance(d, dict):
            return None
        try:
            kcal = float(d.get("calories") or 0)
            protein = float(d.get("protein") or 0)
            carbs = float(d.get("carbs") or 0)
            fats = float(d.get("fats") or 0)
        except (TypeError, ValueError):
            return None
        if kcal <= 0:
            return None
        if protein <= 0:
            protein = round(1.6 * max(35.0, weight or 65), 1)
        if carbs <= 0:
            carbs = max(60.0, round((kcal - protein * 4 - fats * 9) / 4, 1))
        if fats <= 0:
            fats = max(25.0, round((kcal - protein * 4 - carbs * 4) / 9, 1))
        days[key] = {
            "calories": int(round(kcal)),
            "protein": round(protein, 1),
            "carbs": round(carbs, 1),
            "fats": round(fats, 1),
        }
    name = str(raw.get("name") or "").strip()[:10] or "导入的计划"
    summary = str(raw.get("summary") or "").strip()[:120]
    return {
        "mode": mode, "week": week, "days": days,
        "name": name, "summary": summary, "source": "model",
    }


def answer_question(question: str, ctx: dict, user: Optional[dict] = None,
                    use_model: bool = True) -> dict:
    """回答「报告里没有、但能从记录推出来」的问题。模型不可用走规则。"""
    question = (question or "").strip()
    user = user or {}
    last = (ctx.get("days") or [{}])[-1]
    key = _cache_key("ask", ASK_KB_VERSION, question, ctx.get("range_days"),
                     last.get("date"), ctx.get("avg_qer"), ctx.get("avg_calories"))
    _load_cache()
    if key in _cache and netguard.cache_usable(_cache[key]):
        return dict(_cache[key])

    result = None
    if use_model:
        payload = {
            "问题": question,
            "数据范围": "最近 %d 天" % int(ctx.get("range_days") or 7),
            "最近记录": ctx.get("days") or [],
            "今天": ctx.get("today") or {},
            "目标": ctx.get("targets") or {},
            "统计": ctx.get("stats") or {},
            "评分标准": ctx.get("rubric") or QER_RUBRIC,
            "热量预算": ctx.get("budget") or TARGET_KCAL,
            "最近对话": ctx.get("prior") or [],
            "用户": {
                "健康目标": user.get("health_constraint") or "none",
                "吃饭节奏": user.get("meal_rhythm") or "regular",
            },
        }
        result = _call_llm(payload, kind="ask")
    if result is None:
        netguard.raise_if_strict("问问模型暂时不可用")
        result = _rule_answer(question, ctx)
    _cache[key] = result
    _save_cache()
    return dict(result)


_QER_WORDS = ("qer", "评分", "分数", "多少分", "满分", "怎么算", "标准", "为啥", "为什么")


def _qer_answer(q: str, ctx: dict) -> Optional[dict]:
    """按同一份口径拆分数，模型不在也能答对「为什么是 80 不是 70」。"""
    days = [d for d in (ctx.get("days") or []) if (d.get("q") or -1) >= 0]
    if not days:
        return None
    low = q.lower()
    if not any(w in low for w in _QER_WORDS) and not re.search(r"\d{1,2}/\d{1,2}", q):
        return None
    budget = int(ctx.get("budget") or TARGET_KCAL)
    prior = " ".join(
        "%s %s" % (p.get("question") or "", p.get("answer") or "")
        for p in (ctx.get("prior") or []))

    hit = None
    for text in (q, prior):
        for mm, dd in re.findall(r"(\d{1,2})/(\d{1,2})", text):
            tag = "%s/%s" % (mm.zfill(2), dd.zfill(2))
            hit = next((d for d in days if d.get("label") == tag), None)
            if hit:
                break
        if hit:
            break
    if hit is None:
        nums = [int(n) for n in re.findall(r"\d{2,3}", q + " " + prior)]
        for d in days:
            if any(abs(n - int(d.get(k) or 0)) <= 2
                   for n in nums for k in ("q", "e", "r")):
                hit = d
                break

    if hit is None:
        return {
            "answer": "QER 三维各 0-100 分：Q 质量是那几餐菜库质量分按热量加权；"
                      "E 能量看全天热量离预算 %d kcal 差多少，差 10%% 扣 12 分；"
                      "R 节律基准 88，没早餐扣 13、末餐过 21:30 扣 9、只吃两餐扣 12。"
                      % budget,
            "source": "rule",
        }
    notes = "、".join(hit.get("r_notes") or []) or "没有扣分项"
    gap = int(hit.get("calories") or 0) - budget
    return {
        "answer": "%s 是 %d/%d/%d（Q/E/R）。Q 按那几餐的质量分热量加权；"
                  "E 是全天 %d kcal，离预算 %d %s了 %d%%；R 的扣分来自%s。"
                  % (hit.get("label"), hit["q"], hit["e"], hit["r"],
                     int(hit.get("calories") or 0), budget,
                     "超" if gap >= 0 else "差", abs(round(gap * 100 / max(1, budget))),
                     notes),
        "source": "rule",
    }


def _rule_answer(q: str, ctx: dict) -> dict:
    days = [d for d in (ctx.get("days") or []) if (d.get("q") or -1) >= 0]
    tg = ctx.get("targets") or {}
    qer = _qer_answer(q, ctx)
    if qer:
        return qer
    if not days:
        return {"answer": "最近还没有足够的记录，等吃几餐再看。", "source": "rule"}

    def avg(key):
        return sum(float(d.get(key) or 0) for d in days) / len(days)

    def score(d):
        return (float(d.get("q") or 0) + float(d.get("e") or 0) + float(d.get("r") or 0)) / 3

    if "趋势" in q or "一个月" in q or "30天" in q or "摄入" in q:
        n = len(days)
        top = max(days, key=lambda d: float(d.get("calories") or 0))
        return {
            "answer": "近%d天日均%d kcal，蛋白%dg、碳水%dg；%s 最高 %d kcal。"
                      % (n, round(avg("calories")), round(avg("protein")),
                         round(avg("carbs")), top.get("label"), int(top.get("calories"))),
            "source": "rule",
        }

    if "蛋白" in q:
        p, tp = avg("protein"), float(tg.get("protein") or 0)
        if tp <= 0:
            return {"answer": "最近平均每天蛋白 %d 克。" % round(p), "source": "rule"}
        diff = p - tp
        if abs(diff) <= max(5, tp * 0.08):
            return {"answer": "蛋白差不多够了：平均 %d 克，目标 %d 克。" % (round(p), round(tp)),
                    "source": "rule"}
        if diff < 0:
            return {"answer": "蛋白差一点：平均 %d 克，目标 %d 克，差 %d 克。"
                              % (round(p), round(tp), round(-diff)), "source": "rule"}
        return {"answer": "蛋白超了：平均 %d 克，目标 %d 克。" % (round(p), round(tp)),
                "source": "rule"}

    if "碳水" in q or "糖" in q:
        c, tc = avg("carbs"), float(tg.get("carbs") or 0)
        if tc <= 0:
            return {"answer": "最近平均每天碳水 %d 克。" % round(c), "source": "rule"}
        if c > tc * 1.05:
            return {"answer": "碳水偏多：平均 %d 克，目标 %d 克。" % (round(c), round(tc)),
                    "source": "rule"}
        return {"answer": "碳水在目标内：平均 %d 克，目标 %d 克。" % (round(c), round(tc)),
                "source": "rule"}

    if "热量" in q or "卡路里" in q or "kcal" in q.lower():
        c, tc = avg("calories"), float(tg.get("calories") or 0)
        if tc > 0:
            return {"answer": "最近平均每天 %d kcal，目标是 %d kcal。" % (round(c), round(tc)),
                    "source": "rule"}
        return {"answer": "最近平均每天 %d kcal。" % round(c), "source": "rule"}

    if "周末" in q:
        we = [d for d in days if d.get("weekday") in ("周六", "周日")]
        wd = [d for d in days if d.get("weekday") not in ("周六", "周日")]
        if we and wd:
            a = sum(float(d.get("calories") or 0) for d in we) / len(we)
            b = sum(float(d.get("calories") or 0) for d in wd) / len(wd)
            if a > b * 1.1:
                return {"answer": "周末确实吃得多：平均 %d kcal，工作日 %d kcal。"
                                  % (round(a), round(b)), "source": "rule"}
            return {"answer": "周末和工作日差不多：%d 对 %d kcal。" % (round(a), round(b)),
                    "source": "rule"}

    if "最好" in q or "哪天" in q or "最差" in q:
        best = max(days, key=score)
        worst = min(days, key=score)
        if "最差" in q:
            return {"answer": "%s 那天最弱，平均 %d 分。" % (worst.get("label"), round(score(worst))),
                    "source": "rule"}
        return {"answer": "%s 那天最好，平均 %d 分。" % (best.get("label"), round(score(best))),
                "source": "rule"}

    if "记录" in q or "打卡" in q:
        return {"answer": "不用打卡：拍张照就能记——收据或食物照片传上来会自动识别，你只要在拿不准时点一下。", "source": "rule"}

    avg_score = sum(score(d) for d in days) / len(days)
    return {"answer": "最近 %d 天平均 %d 分，记到的餐都算进去了。" % (len(days), round(avg_score)),
            "source": "rule"}


def parse_plan_text(text: str, weight: float) -> Optional[dict]:
    """把一段自然语言计划解析成结构化周期计划；解析不了返回 None。"""
    result = _call_llm({"计划原文": text, "体重kg": weight}, kind="plan")
    if not result:
        netguard.raise_if_strict("训练计划解析模型暂时不可用")
        return None
    return result


LOG_SYSTEM_PROMPT = """你是把口语化的「我吃了什么」拆成一条饮食记录的助手。
用户会用一句话说他刚吃过或不久前吃过什么，你要抽成结构化的一条记录。

只输出 JSON：
{"title": "菜名，2-8 个字", "items": ["食物名 份量"],
 "meal_type": "早餐|午餐|晚餐|加餐", "eaten_time": "HH:MM", "source": "自己做|食堂|饭店|外卖|其他"}

规则：
- eaten_time 用 24 小时制 HH:MM。「一小时前」「中午」这类相对说法，按「现在时间」换算。
- 没说时间就用现在时间。
- meal_type 按时间推：10:30 前早餐，10:30-14:00 午餐，14:00-17:30 加餐，17:30 后晚餐；
  但用户明说「当早餐吃」就按他说的。
- title 取最有代表性的那一样，不要堆一串；多个食物全放进 items。
- 「一根香蕉」这类份量照抄进 items，写成「香蕉 1 根」。
- 没提到在哪吃的，source 填「其他」。
- 只输出 JSON。"""

_LOG_SOURCES = {"自己做", "食堂", "饭店", "外卖", "其他"}
_LOG_TYPES = {"早餐", "午餐", "晚餐", "加餐"}


def _clean_log(raw: dict, now_hm: str) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    title = str(raw.get("title") or "").strip()
    if not title or len(title) > 20:
        return None
    hh, mm = (now_hm.split(":") + ["0"])[:2]
    eaten = str(raw.get("eaten_time") or "").strip()
    m = re.match(r"^(\d{1,2})[:：](\d{1,2})$", eaten)
    if m:
        h, mi = int(m.group(1)), int(m.group(2))
        eaten = "%02d:%02d" % (min(23, max(0, h)), min(59, max(0, mi)))
    else:
        eaten = "%02d:%02d" % (int(hh), int(mm))

    meal_type = str(raw.get("meal_type") or "").strip()
    if meal_type not in _LOG_TYPES:
        hour = int(eaten[:2])
        meal_type = ("早餐" if hour < 10 else "午餐" if hour < 14
                     else "加餐" if hour < 17 else "晚餐")

    items_in = raw.get("items")
    items = []
    if isinstance(items_in, list):
        items = [str(x).strip()[:24] for x in items_in if str(x).strip()][:6]
    if not items:
        items = [title]

    source = str(raw.get("source") or "").strip()
    if source not in _LOG_SOURCES:
        source = "其他"
    return {"title": title, "items": items, "meal_type": meal_type,
            "eaten_time": eaten, "source": source}


def parse_log_text(text: str, now_hm: str) -> Optional[dict]:
    """把「我一小时前吃了根香蕉」拆成一条待写入的记录；拆不了返回 None。"""
    result = _call_llm({"原话": text, "现在时间": now_hm}, kind="log")
    if not result:
        netguard.raise_if_strict("口语记录解析模型暂时不可用")
        return _rule_log(text, now_hm)
    return result


_TIME_WORDS = [
    ("半小时前", 0.5), ("半个小时前", 0.5), ("一个小时前", 1), ("1 小时前", 1),
    ("1小时前", 1), ("两小时前", 2), ("2小时前", 2), ("三小时前", 3), ("刚才", 0.3),
    ("刚刚", 0.3), ("早上", -1), ("中午", -2), ("下午", -3), ("晚上", -4),
]
_MEAL_WORDS = [("早餐", "早餐"), ("早饭", "早餐"), ("午饭", "午餐"), ("午餐", "午餐"),
               ("晚饭", "晚餐"), ("晚餐", "晚餐"), ("夜宵", "加餐"), ("加餐", "加餐")]
_EAT_MARKERS = ("吃了", "喝了", "吃过", "补一餐", "补记", "记一下", "帮我记", "来的", "塞了")


def _rule_log(text: str, now_hm: str) -> Optional[dict]:
    """模型不在时的兜底：从「我 X 前吃了 Y」里抠出 Y 当菜名。"""
    if not any(w in text for w in _EAT_MARKERS):
        return None
    body = text
    for mark in _EAT_MARKERS:
        i = body.find(mark)
        if i >= 0:
            body = body[i + len(mark):]
            break
    title = re.split(r"[，。；,.!？?、\n]", body)[0]
    title = re.sub(r"^(一些|一点|半根|一根|一个|一份|一碗|一杯|一盘|我|了)+", "", title).strip()
    title = title[:12]
    if not title:
        return None

    h, mi = (now_hm.split(":") + ["0"])[:2]
    mins = int(h) * 60 + int(mi)
    for word, delta in _TIME_WORDS:
        if word in text and delta > 0:
            mins -= int(delta * 60)
            break
    else:
        for word, kind in (("早上", 7 * 60 + 30), ("中午", 12 * 60 + 10),
                           ("下午", 15 * 60 + 30), ("晚上", 19 * 60)):
            if word in text:
                mins = kind
                break
    mins = max(0, min(23 * 60 + 59, mins))
    eaten = "%02d:%02d" % (mins // 60, mins % 60)

    meal_type = ""
    for word, kind in _MEAL_WORDS:
        if word in text:
            meal_type = kind
            break
    if not meal_type:
        hour = mins // 60
        meal_type = ("早餐" if hour < 10 else "午餐" if hour < 14
                     else "加餐" if hour < 17 else "晚餐")
    source = next((s for s in ("外卖", "食堂", "饭店", "自己做") if s in text), "其他")
    return {"title": title, "items": [title], "meal_type": meal_type,
            "eaten_time": eaten, "source": source}


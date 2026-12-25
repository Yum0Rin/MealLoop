"""营养与餐次领域逻辑：目标计算、餐次视图、反馈闭环、补记与问答上下文。"""

from __future__ import annotations

import json
import re
from datetime import date, datetime, timedelta
from typing import List, Optional

from .. import ask_agent, fooddb, netguard, nutrition_agent
from ..core import db
from ..qer import RUBRIC_CN, meal_scores
from .demo_data import _DEMO_TARGET_KCAL, demo_day

CONSTRAINT_META = {
    "none": {"label": "通用", "hint": ""},
    "low_fat": {
        "label": "控脂",
        "hint": "按控脂目标：优先低脂，奶油类已标出。",
    },
    "low_sugar": {
        "label": "控糖",
        "hint": "按控糖目标：优先低糖，主食按目标折算。",
    },
    "muscle": {
        "label": "增肌减脂",
        "hint": "按训练目标：优先高蛋白。",
    },
}

BASE_TARGETS = {"protein": 160, "carbs": 130, "fats": 70}

ACTIVITY_FACTOR = {"sedentary": 1.2, "light": 1.375, "moderate": 1.55, "high": 1.725}

FILLING_NUTRITION = {
    "韭菜鸡蛋/素馅": {"calories": 420, "protein": 15, "carbs": 56, "fats": 9},
    "猪肉/牛肉馅": {"calories": 560, "protein": 24, "carbs": 54, "fats": 26},
    "三鲜/混合馅": {"calories": 490, "protein": 20, "carbs": 56, "fats": 15},
}

GAP_FOODS = {
    "drink": {
        "title": "无糖茶/黑咖啡",
        "portion": "1 杯",
        "calories": 20,
        "protein": 0,
        "carbs": 4,
        "fats": 0,
    },
    "snack": {
        "title": "坚果/酸奶",
        "portion": "1 小份",
        "calories": 180,
        "protein": 8,
        "carbs": 12,
        "fats": 12,
    },
    "fruit": {
        "title": "水果",
        "portion": "1 份",
        "calories": 90,
        "protein": 1,
        "carbs": 22,
        "fats": 0,
    },
}


# ---------------------------------------------------------------- 基础读写

def get_user(conn):
    row = conn.execute("SELECT * FROM users ORDER BY id LIMIT 1").fetchone()
    return dict(row) if row else None


def get_settings(conn, user_id: int):
    row = conn.execute("SELECT * FROM settings WHERE user_id = ?", (user_id,)).fetchone()
    if row:
        return dict(row)
    conn.execute(
        "INSERT INTO settings (user_id, ask_enabled, ask_daily_limit, skip_date, gap_dismissed_date, gap_check_enabled, updated_at) VALUES (?, 1, 2, '', '', 1, ?)",
        (user_id, db.now_str()),
    )
    conn.commit()
    return dict(
        conn.execute("SELECT * FROM settings WHERE user_id = ?", (user_id,)).fetchone()
    )


def stats(conn, user_id: int):
    total_feedback = conn.execute(
        "SELECT COUNT(*) FROM feedback WHERE user_id = ?", (user_id,)
    ).fetchone()[0]
    confirm = conn.execute(
        "SELECT COUNT(*) FROM feedback WHERE user_id = ? AND action = 'confirm'",
        (user_id,),
    ).fetchone()[0]
    deny = conn.execute(
        "SELECT COUNT(*) FROM feedback WHERE user_id = ? AND action = 'deny'",
        (user_id,),
    ).fetchone()[0]
    skip = conn.execute(
        "SELECT COUNT(*) FROM feedback WHERE user_id = ? AND action = 'skip_today'",
        (user_id,),
    ).fetchone()[0]
    low_conf = conn.execute(
        "SELECT COUNT(*) FROM meals WHERE user_id = ? AND confidence < 0.75",
        (user_id,),
    ).fetchone()[0]
    auto_reports = conn.execute(
        "SELECT COUNT(*) FROM meals WHERE user_id = ?", (user_id,)
    ).fetchone()[0]
    manual_actions = total_feedback
    return {
        "total_feedback": total_feedback,
        "confirm": confirm,
        "deny": deny,
        "skip": skip,
        "low_conf": low_conf,
        "correction_rate": round(deny / total_feedback * 100) if total_feedback else 0,
        "auto_reports": auto_reports,
        "manual_actions": manual_actions,
        "saved_steps": max(auto_reports - manual_actions, 0),
        "low_conf_ratio": round(low_conf / auto_reports * 100) if auto_reports else 0,
    }


# ---------------------------------------------------------------- 目标与画像

def compute_targets(sex: str, age: int, height: float, weight: float,
                    activity: str, goal: str) -> dict:
    """按 Mifflin-St Jeor 算基础代谢，再按目的分配三大营养素。"""
    age = max(14, min(80, int(age or 24)))
    height = max(120.0, min(220.0, float(height or 170)))
    weight = max(35.0, min(180.0, float(weight or 65)))
    sex = "female" if sex == "female" else "male"
    bmr = 10 * weight + 6.25 * height - 5 * age + (5 if sex == "male" else -161)
    factor = ACTIVITY_FACTOR.get(activity or "light", 1.375)
    tdee = bmr * factor

    if goal == "low_fat":
        kcal = tdee * 0.85
        protein = 1.6 * weight
        fats = kcal * 0.20 / 9.0
        carbs = (kcal - protein * 4 - fats * 9) / 4.0
    elif goal == "low_sugar":
        kcal = tdee * 0.95
        protein = 1.5 * weight
        carbs = kcal * 0.45 / 4.0
        fats = (kcal - protein * 4 - carbs * 4) / 9.0
    elif goal == "muscle":
        kcal = tdee * 1.05
        protein = 1.8 * weight
        fats = kcal * 0.25 / 9.0
        carbs = (kcal - protein * 4 - fats * 9) / 4.0
    else:
        kcal = tdee
        protein = 1.2 * weight
        fats = kcal * 0.28 / 9.0
        carbs = (kcal - protein * 4 - fats * 9) / 4.0

    carbs = max(60.0, carbs)
    kcal = protein * 4 + carbs * 4 + fats * 9
    return {
        "calories": int(round(kcal)),
        "protein": round(protein, 1),
        "carbs": round(carbs, 1),
        "fats": round(fats, 1),
        "bmr": int(round(bmr)),
        "tdee": int(round(tdee)),
    }


def _protein_factor(goal: str) -> float:
    return {"low_fat": 1.6, "low_sugar": 1.5, "muscle": 1.8}.get(goal, 1.2)


def compute_plan_defaults(sex: str, age: int, height: float, weight: float,
                          activity: str, goal: str) -> dict:
    """按健身圈常见做法给三档推荐：训练日高碳、休息日低碳、碳循环再分高/中/低。

    蛋白基本恒定（g/kg），脂肪补足剩余热量，碳水按日类型拉开。
    """
    base = compute_targets(sex, age, height, weight, activity, goal)
    w = max(35.0, min(180.0, float(weight or 65)))
    tdee = float(base["tdee"])
    p = _protein_factor(goal) * w

    def pack(kcal: float, carb_g: float) -> dict:
        carbs = max(40.0, carb_g)
        fats = max(25.0, (kcal - p * 4 - carbs * 4) / 9.0)
        total = p * 4 + carbs * 4 + fats * 9
        return {
            "calories": int(round(total)),
            "protein": round(p, 1),
            "carbs": round(carbs, 1),
            "fats": round(fats, 1),
        }

    return {
        "train": pack(tdee * 1.02, 4.5 * w),
        "rest": pack(tdee * 0.85, 2.5 * w),
        "high": pack(tdee * 1.05, 5.0 * w),
        "mid": pack(tdee * 0.95, 3.0 * w),
        "low": pack(tdee * 0.85, 1.2 * w),
    }


def _plan_target_for(plan: dict):
    """按今天是周几，从计划里取出对应的那套目标。"""
    mode = (plan or {}).get("mode")
    if mode not in ("training_rest", "cycle"):
        return None
    week = plan.get("week") or []
    if len(week) != 7:
        return None
    key = week[date.today().weekday()]
    tgt = (plan.get("days") or {}).get(key)
    if not tgt:
        return None
    return {
        "protein": tgt.get("protein", 0),
        "carbs": tgt.get("carbs", 0),
        "fats": tgt.get("fats", 0),
    }


def profile_for(user):
    constraint = (user or {}).get("health_constraint") or "none"
    if constraint not in CONSTRAINT_META:
        constraint = "none"
    targets = dict(BASE_TARGETS)
    if constraint == "low_fat":
        targets = {"protein": 90, "carbs": 180, "fats": 45}
    elif constraint == "low_sugar":
        targets = {"protein": 100, "carbs": 120, "fats": 60}
    elif constraint == "muscle":
        if user.get("training_day"):
            targets = {"protein": 140, "carbs": 200, "fats": 70}
        else:
            targets = {"protein": 110, "carbs": 150, "fats": 70}
    # 高级计划（训练日/休息日、碳循环）优先于单套目标。
    plan = {}
    try:
        plan = json.loads((user or {}).get("plan_json") or "{}")
    except (ValueError, TypeError):
        plan = {}
    plan_target = _plan_target_for(plan)
    if plan_target:
        targets = plan_target
    # 走完引导后，用户自己确认/改过的目标优先。
    elif (user or {}).get("target_protein") and (user or {}).get("target_calories"):
        targets = {
            "protein": user["target_protein"],
            "carbs": user["target_carbs"],
            "fats": user["target_fats"],
        }
    return {
        "constraint": constraint,
        "label": CONSTRAINT_META[constraint]["label"],
        "hint": CONSTRAINT_META[constraint]["hint"],
        "targets": targets,
        "meal_rhythm": (user or {}).get("meal_rhythm") or "regular",
        "is_training_day": bool((user or {}).get("training_day")),
    }


# ---------------------------------------------------------------- 餐次与汇总

def next_move_for(totals, profile):
    c = profile["constraint"]
    targets = profile["targets"]
    fats = totals["fats"]
    protein = totals["protein"]
    carbs = totals["carbs"]
    if c == "low_fat":
        if fats > targets["fats"]:
            return (
                f"今天脂肪 {fats:.0f}g，已超过控脂目标 {targets['fats']}g；"
                "下一餐优先清蒸/水煮，避开油炸、肥肉和奶油浓汤。"
            )
        return (
            f"控脂目标还剩 {max(targets['fats'] - fats, 0):.0f}g 脂肪；"
            "下一餐优先鱼/鸡胸/豆腐，做法清淡。"
        )
    if c == "low_sugar":
        if carbs > targets["carbs"]:
            return (
                f"今天碳水 {carbs:.0f}g，已超过控糖目标 {targets['carbs']}g；"
                "下一餐先吃蔬菜和蛋白质，主食换粗粮，不喝含糖饮料。"
            )
        return (
            f"控糖目标还剩 {max(targets['carbs'] - carbs, 0):.0f}g 碳水；"
            "下一餐先菜后饭，主食选粗粮。"
        )
    if c == "muscle":
        if profile["is_training_day"]:
            if protein < targets["protein"]:
                return (
                    f"训练日蛋白目标 {targets['protein']}g，目前 {protein:.0f}g；"
                    "下一餐补 30g 蛋白 + 一份主食。"
                )
            return "训练日蛋白质已达标，下一餐保持蛋白质，主食按训练量调整。"
        if protein < targets["protein"]:
            return (
                f"休息日蛋白目标 {targets['protein']}g，目前 {protein:.0f}g；"
                "下一餐补 25g 蛋白，主食适量。"
            )
        return "休息日蛋白质已达标，下一餐优先蔬菜和水分。"
    if protein < 100:
        return "下一餐优先补 30g 蛋白质，主食减半。"
    if carbs > 150:
        return "下一餐把主食减半，加一份绿叶菜。"
    return "保持当前节奏，下一餐优先蔬菜和蛋白质。"


def rhythm_info(meals):
    if not meals:
        return {"count": 0, "longest_gap": "—", "late": False}
    times = [datetime.strptime(m["time"], "%H:%M") for m in meals]
    gaps = [
        (times[i + 1] - times[i]).total_seconds() / 3600
        for i in range(len(times) - 1)
    ]
    longest = max(gaps) if gaps else 0
    h = int(longest)
    m = round((longest - h) * 60)
    return {
        "count": len(meals),
        "longest_gap": f"{h}h{m:02d}m" if gaps else "—",
        "late": times[-1].hour >= 21,
    }


def find_gap(meals):
    if len(meals) < 2:
        return None
    times = [datetime.strptime(m["time"], "%H:%M") for m in meals]
    gaps = [
        (times[i + 1] - times[i]).total_seconds() / 3600
        for i in range(len(times) - 1)
    ]
    idx = max(range(len(gaps)), key=lambda i: gaps[i])
    if gaps[idx] < 5:
        return None
    mid = times[idx] + (times[idx + 1] - times[idx]) / 2
    return {
        "start": meals[idx]["time"],
        "end": meals[idx + 1]["time"],
        "hours": round(gaps[idx], 1),
        "mid": mid.strftime("%H:%M"),
    }


def candidates_for(profile):
    c = profile["constraint"]
    if c == "low_fat":
        return [
            {"name": "土豆泥", "tag": "低脂"},
            {"name": "南瓜粥", "tag": "低脂"},
            {"name": "鸡蛋羹", "tag": "低脂"},
            {"name": "奶油蘑菇汤", "tag": "高脂"},
            {"name": "其他", "tag": ""},
        ]
    if c == "low_sugar":
        return [
            {"name": "鸡蛋羹", "tag": "低糖"},
            {"name": "豆腐羹", "tag": "低糖"},
            {"name": "土豆泥", "tag": ""},
            {"name": "南瓜粥", "tag": ""},
            {"name": "其他", "tag": ""},
        ]
    if c == "muscle":
        return [
            {"name": "鸡蛋羹", "tag": "高蛋白"},
            {"name": "鸡胸肉粥", "tag": "高蛋白"},
            {"name": "土豆泥", "tag": ""},
            {"name": "南瓜粥", "tag": ""},
            {"name": "其他", "tag": ""},
        ]
    return [
        {"name": "土豆泥", "tag": ""},
        {"name": "玉米浓汤", "tag": ""},
        {"name": "南瓜粥", "tag": ""},
        {"name": "奶油蘑菇汤", "tag": ""},
        {"name": "其他", "tag": ""},
    ]


def filling_candidates_for(profile):
    c = profile["constraint"]
    if c == "low_fat":
        return [
            {"name": "韭菜鸡蛋/素馅", "tag": "低脂"},
            {"name": "三鲜/混合馅", "tag": ""},
            {"name": "猪肉/牛肉馅", "tag": "高脂"},
        ]
    if c == "low_sugar":
        return [
            {"name": "韭菜鸡蛋/素馅", "tag": "低糖"},
            {"name": "三鲜/混合馅", "tag": ""},
            {"name": "猪肉/牛肉馅", "tag": ""},
        ]
    if c == "muscle":
        return [
            {"name": "猪肉/牛肉馅", "tag": "高蛋白"},
            {"name": "三鲜/混合馅", "tag": "高蛋白"},
            {"name": "韭菜鸡蛋/素馅", "tag": ""},
        ]
    return [
        {"name": "猪肉/牛肉馅", "tag": ""},
        {"name": "韭菜鸡蛋/素馅", "tag": ""},
        {"name": "三鲜/混合馅", "tag": ""},
    ]


def meal_dict(row):
    m = dict(row)
    m["items"] = json.loads(m.get("items") or "[]")
    m["time"] = (m.get("eaten_at") or "")[11:16]
    m["date"] = (m.get("eaten_at") or "")[:10]
    return m


def get_meals_today(conn, user_id: int):
    today = db.today_str()
    rows = conn.execute(
        "SELECT * FROM meals WHERE user_id = ? AND substr(eaten_at, 1, 10) = ? ORDER BY eaten_at",
        (user_id, today),
    ).fetchall()
    return [meal_dict(r) for r in rows]


def compute_summary(meals, profile=None):
    if profile is None:
        profile = profile_for({})
    if not meals:
        return {
            "totals": {"calories": 0, "protein": 0, "carbs": 0, "fats": 0},
            "qer": {"q": 0, "e": 0, "r": 0},
            "macro": {"protein": 0, "carbs": 0, "fats": 0},
            "nutrients": {"protein": 0, "carbs": 0, "fats": 0},
            "next_move": "今天还没有记录；拍一张收据或食物照片，自动识别入餐次。",
            "targets": profile["targets"],
            "profile": profile,
        }

    totals = {
        "calories": sum(m["calories"] for m in meals),
        "protein": round(sum(m["protein"] for m in meals), 1),
        "carbs": round(sum(m["carbs"] for m in meals), 1),
        "fats": round(sum(m["fats"] for m in meals), 1),
    }
    qer = {
        "q": round(sum(m["qer_quality"] for m in meals) / len(meals)),
        "e": round(sum(m["qer_energy"] for m in meals) / len(meals)),
        "r": round(sum(m["qer_rhythm"] for m in meals) / len(meals)),
    }

    p_cal = totals["protein"] * 4
    c_cal = totals["carbs"] * 4
    f_cal = totals["fats"] * 9
    macro_total = p_cal + c_cal + f_cal
    if macro_total:
        macro = {
            "protein": round(p_cal / macro_total * 100),
            "carbs": round(c_cal / macro_total * 100),
            "fats": round(f_cal / macro_total * 100),
        }
    else:
        macro = {"protein": 0, "carbs": 0, "fats": 0}

    targets = profile["targets"]
    nutrients = {
        key: round(totals[key] / targets[key] * 100) for key in targets
    }

    next_move = next_move_for(totals, profile)

    return {
        "totals": totals,
        "qer": qer,
        "macro": macro,
        "nutrients": nutrients,
        "next_move": next_move,
        "targets": targets,
        "profile": profile,
    }


def build_bridge(m, corrected_title: str, prev=None):
    """把一次修正接到下游：下一餐建议 / 社区卡片 / 补货清单。

    演示口径：用合成数据展示闭环，数值不是线上真实结果。
    """
    title = corrected_title or m["title"]
    prev = prev or {}
    changed = []
    for key, label, unit in (
        ("calories", "热量", " kcal"),
        ("protein", "蛋白质", "g"),
        ("fats", "脂肪", "g"),
    ):
        old = prev.get(key)
        new = m.get(key)
        if isinstance(old, (int, float)) and isinstance(new, (int, float)) and abs(new - old) >= 1:
            changed.append(f"{label} {old:g}→{new:g}{unit}")

    if changed:
        next_move = "这餐按「" + title + "」重算：" + "，".join(changed) + "。"
    elif m.get("uncertainty") == "composition":
        next_move = "这餐按「" + title + "」计入，下一餐蛋白质补到 20–25g。"
    elif m.get("texture") == "pureed":
        next_move = "这餐按「" + title + "」计入，下一餐优先补一份蛋白质。"
    elif m["protein"] < 15:
        next_move = "下一餐优先补 25–30g 蛋白质，主食减半，加一份绿叶菜。"
    else:
        next_move = "下一餐保持蛋白质和蔬菜，主食按饥饿感来。"

    community = f"今天这张分享卡片会写「{title}」；同一家店再点，也按这个名字记。"
    if changed and isinstance(prev.get("fats"), (int, float)):
        fat_drop = prev["fats"] - m["fats"]
        if fat_drop >= 3:
            shopping = (
                f"脂肪少了约 {fat_drop:g}g，下一餐不用刻意控油；"
                f"蛋白质还差 {max(20 - m['protein'], 0):g}g，加一杯无糖酸奶就够。"
            )
        else:
            shopping = "补货清单按今天剩下的蛋白质缺口排，优先无糖酸奶或即食鸡胸。"
    else:
        shopping = "补货清单按今天剩下的蛋白质缺口排，优先无糖酸奶或即食鸡胸。"

    return {
        "title": title,
        "next_move": next_move,
        "community": community,
        "shopping": shopping,
        "synthetic": True,
    }


def recent_meals(conn, user_id: int, exclude_id: int = 0, limit: int = 12):
    """取用户最近几餐，给营养估算智能体当“他平时怎么吃”的参照。"""
    rows = conn.execute(
        """
        SELECT * FROM meals
         WHERE user_id = ? AND id != ?
         ORDER BY eaten_at DESC, id DESC
         LIMIT ?
        """,
        (user_id, exclude_id, limit),
    ).fetchall()
    return [dict(r) for r in rows]


def meal_view(conn, meal_row, user):
    m = meal_dict(meal_row)
    user_id = user["id"]
    profile = profile_for(user)
    settings = get_settings(conn, user_id)
    today = db.today_str()

    feedback_row = conn.execute(
        "SELECT * FROM feedback WHERE meal_id = ? ORDER BY id DESC LIMIT 1",
        (m["id"],),
    ).fetchone()
    feedback = dict(feedback_row) if feedback_row else None
    undo_row = conn.execute(
        "SELECT * FROM undo_log WHERE user_id = ? AND meal_id = ? ORDER BY id DESC LIMIT 1",
        (user_id, m["id"]),
    ).fetchone()

    asked_today = conn.execute(
        "SELECT COUNT(*) FROM feedback WHERE user_id = ? AND action IN ('confirm','deny','accept_estimate') AND substr(created_at, 1, 10) = ?",
        (user_id, today),
    ).fetchone()[0]

    show_ask = (
        (m["confidence"] < 0.75 or bool(m.get("uncertainty")))
        and settings["ask_enabled"] == 1
        and settings["skip_date"] != today
        and feedback is None
        and (
            settings["ask_daily_limit"] <= 0
            or asked_today < settings["ask_daily_limit"]
        )
    )

    bridge = None
    if feedback:
        if feedback["action"] == "confirm":
            status_text = "已确认，谢谢你的反馈。"
        elif feedback["action"] == "deny":
            status_text = f"已记住：{feedback['corrected_title'] or m['title']}。下次类似情况会少问。"
            prev = None
            if undo_row and undo_row["kind"] == "meal":
                try:
                    prev = json.loads(undo_row["payload"] or "{}")
                except (TypeError, ValueError):
                    prev = None
            bridge = build_bridge(m, feedback["corrected_title"], prev)
        elif feedback["action"] == "accept_estimate":
            status_text = "已按平均值估算，不再追问这餐。"
        else:
            status_text = "今天不再询问。"
    elif undo_row and undo_row["kind"] == "meal" and m["status"] == "corrected":
        # 单击改食材/营养后没有反馈记录，也从撤回快照接上下游说明。
        try:
            prev = json.loads(undo_row["payload"] or "{}")
        except (TypeError, ValueError):
            prev = None
        bridge = build_bridge(m, m["title"], prev)
        status_text = ""
    else:
        status_text = ""

    # 识别把握不足时，顺手给一个按用户习惯估的营养值；模型超时就走本地规则。
    agent = None
    agent_error = ""
    if feedback is None and (m["confidence"] < 0.75 or bool(m.get("uncertainty"))):
        try:
            agent = nutrition_agent.estimate_meal(
                m, recent_meals(conn, user_id, exclude_id=m["id"]), user
            )
        except netguard.ModelUnavailable as exc:
            agent = None
            agent_error = str(exc)
        except Exception:
            agent = None

    return {
        "meal": m,
        "settings": settings,
        "feedback": feedback,
        "can_undo": bool(undo_row),
        "show_ask": show_ask,
        "ask_kind": m.get("uncertainty") or "confidence",
        "status_text": status_text,
        "toast_message": status_text,
        "bridge": bridge,
        "agent": agent,
        "agent_error": agent_error,
        "asked_today": asked_today,
        "remaining_asks": max(settings["ask_daily_limit"] - asked_today, 0),
        "profile": profile,
        "candidates": candidates_for(profile),
        "filling_candidates": filling_candidates_for(profile),
        "profile_hint": profile["hint"],
        "is_external": any(
            k in (m.get("source") or "") for k in ("外卖", "饭店", "食堂")
        ),
    }


# ---------------------------------------------------------------- 手动补记与图片确认

def clock_hour(text) -> float:
    try:
        hh, mm = str(text).split(" ")[-1].split(":")[:2]
        return int(hh) + int(mm) / 60
    except (ValueError, IndexError):
        return 12.0


def manual_qer(calories: int, protein: float, carbs: float, fats: float,
               meal_type: str = "", hour: float = 12.0, source: str = ""):
    return meal_scores(calories, protein, carbs, fats, meal_type, hour, source)


def normalize_items(items, title: str, fallback_portion: str = "1 份"):
    out = []
    for it in items or []:
        if not isinstance(it, dict):
            continue
        name = str(it.get("name") or "").strip()
        if not name:
            continue
        clean = {
            "name": name[:40],
            "portion": str(it.get("portion") or "").strip()[:24] or "1 份",
            "confidence": _clamp_confidence(it.get("confidence", 0.8)),
        }
        for key in ("qty", "amount", "calories", "protein", "carbs", "fats"):
            if it.get(key) is not None:
                clean[key] = it.get(key)
        out.append(clean)
    if out:
        return out
    return [{"name": title, "portion": fallback_portion, "confidence": 1.0}]


def _clamp_confidence(value) -> float:
    try:
        num = float(value)
    except (TypeError, ValueError):
        return 0.8
    return round(max(0.0, min(1.0, num)), 2)


def insert_manual_meal(conn, user, title, meal_type="加餐", eaten_time="", source="",
                       calories=None, protein=None, carbs=None, fats=None,
                       confidence=1.0, items=None, uncertainty="", image_kind="",
                       recognition_source="", status="manual"):
    """落一条餐：菜名 → 菜库/智能体估营养 → 算 QER → 写库。"""
    title = (title or "").strip()
    if not title:
        return None
    if not re.match(r"^\d{1,2}:\d{2}$", eaten_time or ""):
        eaten_time = datetime.now().strftime("%H:%M")
    else:
        h, mi = eaten_time.split(":")
        eaten_time = "%02d:%02d" % (min(23, int(h)), min(59, int(mi)))
    if meal_type not in {"早餐", "午餐", "晚餐", "加餐"}:
        meal_type = "加餐"
    if source not in {"自己做", "食堂", "饭店", "外卖", "其他", "手动补记",
                      "收据识别", "照片识别"}:
        source = "手动补记"

    estimate = fooddb.match(title, "1 份", allow_online=False)
    if estimate["matched"]:
        base_cal = estimate["calories"]
        base_pro, base_carb, base_fat = (estimate["protein"], estimate["carbs"],
                                         estimate["fats"])
        portion = f"{estimate['grams']}g"
    elif calories is None:
        guess = nutrition_agent.estimate_meal(
            {"title": title, "source": source, "texture": "solid", "confidence": 0.4,
             "calories": 0, "protein": 0, "carbs": 0, "fats": 0, "items": []},
            recent_meals(conn, user["id"]),
            user,
        )
        base_cal, base_pro = guess["calories"], guess["protein"]
        base_carb, base_fat = guess["carbs"], guess["fats"]
        portion = "手动补记"
    else:
        base_cal, base_pro, base_carb, base_fat = 450, 20.0, 50.0, 15.0
        portion = "手动补记"

    cal = max(0, min(int(calories) if calories is not None else base_cal, 3000))
    pro = max(0, min(float(protein) if protein is not None else base_pro, 300))
    carb = max(0, min(float(carbs) if carbs is not None else base_carb, 500))
    fat = max(0, min(float(fats) if fats is not None else base_fat, 300))
    q, e, r = manual_qer(cal, pro, carb, fat, meal_type, clock_hour(eaten_time), source)
    items_payload = normalize_items(items, title, portion)
    conf = _clamp_confidence(confidence)
    cur = conn.execute(
        """
        INSERT INTO meals
          (user_id, eaten_at, meal_type, title, source, texture, uncertainty,
           confidence, calories, protein, carbs, fats, qer_quality, qer_energy,
           qer_rhythm, items, status, image_kind, recognition_source, created_at)
        VALUES (?, ?, ?, ?, ?, 'solid', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (
            user["id"], f"{db.today_str()} {eaten_time}", meal_type, title, source,
            uncertainty or "", conf, cal, pro, carb, fat, q, e, r,
            json.dumps(items_payload, ensure_ascii=False), status,
            image_kind or "", recognition_source or "", db.now_str(),
        ),
    )
    conn.commit()
    return {"meal_id": cur.lastrowid, "calories": cal, "protein": pro,
            "carbs": carb, "fats": fat, "meal_type": meal_type,
            "eaten_time": eaten_time, "source": source,
            "confidence": conf}


# 兼容旧函数名
_insert_manual_meal = insert_manual_meal
_clock_hour = clock_hour
_manual_qer = manual_qer
_stats = stats


# ---------------------------------------------------------------- 问答辅助

def ask_context(conn, user, days=7):
    """给问答准备的近 7 天上下文：分数、摄入、目标、统计。"""
    meals = get_meals_today(conn, user["id"])
    profile = profile_for(user)
    summary = compute_summary(meals, profile)
    tg = dict(summary["targets"])
    tg["calories"] = int(round(tg["protein"] * 4 + tg["carbs"] * 4 + tg["fats"] * 9))
    today = {
        "calories": summary["totals"]["calories"],
        "protein": summary["totals"]["protein"],
        "carbs": summary["totals"]["carbs"],
        "fats": summary["totals"]["fats"],
    }
    days_out = []
    for i in range(7):
        d = date.today() - timedelta(days=6 - i)
        label = d.strftime("%m/%d")
        wd = "周" + "一二三四五六日"[d.weekday()]
        if d == date.today():
            days_out.append({"label": label, "weekday": wd,
                             "q": summary["qer"]["q"], "e": summary["qer"]["e"],
                             "r": summary["qer"]["r"], "r_notes": [], **today})
            continue
        demo = demo_day(d)
        if demo.get("no_data"):
            days_out.append({"label": label, "weekday": wd, "q": -1, "e": -1, "r": -1,
                             "calories": 0, "protein": 0, "carbs": 0, "fats": 0})
            continue
        days_out.append({
            "label": label, "weekday": wd,
            "q": demo["q"], "e": demo["e"], "r": demo["r"],
            "r_notes": demo.get("r_notes") or [],
            "calories": demo["calories"], "protein": demo["protein"],
            "carbs": round(sum(m["carbs"] for m in demo["meals"]), 1),
            "fats": round(sum(m["fats"] for m in demo["meals"]), 1),
        })
    valid = [x for x in days_out if x["q"] >= 0]
    avg_qer = round(sum((x["q"] + x["e"] + x["r"]) / 3 for x in valid) / len(valid)) if valid else 0
    avg_cal = round(sum(x["calories"] for x in valid) / len(valid)) if valid else 0
    return {
        "days": days_out, "today": today, "targets": tg,
        "stats": stats(conn, user["id"]),
        "avg_qer": avg_qer, "avg_calories": avg_cal,
        "rubric": RUBRIC_CN, "budget": _DEMO_TARGET_KCAL,
    }


_LOG_MARKS = ("补一餐", "补记", "帮我记", "记一下", "我刚吃", "我刚喝", "我吃了", "我喝了",
              "刚才吃", "刚才喝", "吃了一", "吃了个", "吃了根", "吃了半", "吃了两", "喝了一")
_LOG_STOPS = ("？", "?", "吗", "怎么", "为什么", "为啥", "多少", "准不准", "标准")


def looks_like_log(text: str) -> bool:
    """像「让 agent 顺手记一笔」而不是在提问。"""
    if len(text) > 40:
        return False
    if any(w in text for w in _LOG_STOPS):
        return False
    return any(w in text for w in _LOG_MARKS)


def ask_intent(text: str, user, conn) -> Optional[dict]:
    """对话里能直接落地的设置改动。命不中返回 None，交给问答/计划解析。"""
    short = len(text) <= 30
    if looks_like_log(text):
        logged = ask_agent.parse_log_text(text, datetime.now().strftime("%H:%M"))
        if logged:
            added = insert_manual_meal(
                conn, user, logged["title"], logged["meal_type"],
                logged["eaten_time"], logged["source"])
            if added:
                return {
                    "reply": "补上了：%s（%s %s）约 %d kcal，已经计进今天。"
                             % (logged["title"], added["meal_type"], added["eaten_time"],
                                added["calories"])
                             + "数字不对就在今日页点进去改。",
                    "action": "meal",
                }
        return {"reply": "这句我没能拆成一条记录。今日页「添加一餐」里选图识别或手动补记都行。",
                "action": "none"}
    goal_map = {"控糖": "low_sugar", "控脂": "low_fat", "增肌": "muscle", "无特殊": "none"}
    if short and any(w in text for w in ("改成", "换成", "设为", "目标")) and "计划" not in text:
        for word, key in goal_map.items():
            if word in text:
                conn.execute(
                    "UPDATE users SET health_constraint=?, target_calories=0, "
                    "target_protein=0, target_carbs=0, target_fats=0 WHERE id=?",
                    (key, user["id"]))
                conn.commit()
                return {"reply": "好，目标换成「" + word + "」了，今天的报告已经按新目标算。",
                        "action": "profile"}
    if short and any(w in text for w in ("不想被问", "别问", "关掉询问", "不要问")):
        conn.execute("UPDATE settings SET ask_enabled=0 WHERE user_id=?", (user["id"],))
        conn.commit()
        return {"reply": "好，不再主动问你了。设置里随时能打开。", "action": "settings"}
    if short and ("今天练" in text or "训练日" in text or "今天训练" in text):
        conn.execute("UPDATE users SET training_day=1 WHERE id=?", (user["id"],))
        conn.commit()
        return {"reply": "记下了，今天按训练日算，蛋白和碳水目标上调。", "action": "profile"}
    return None


def looks_like_plan(text: str) -> bool:
    if len(text) < 60:
        return False
    keys = ("训练", "碳水", "蛋白", "周一", "每周", "餐", "kcal", "克")
    return sum(1 for k in keys if k in text) >= 2


# 兼容旧函数名
_ask_context = ask_context
_looks_like_log = looks_like_log
_ask_intent = ask_intent
_looks_like_plan = looks_like_plan

"""历史演示数据：过去几周的餐次由固定种子生成，同一天永远同一份。

隔一阵留一天「未拍照 / 未记录」：用来演示一整天没有记录时长什么样。
"""

from __future__ import annotations

import random
from datetime import date
from typing import List, Optional

from ..qer import day_energy, day_quality, day_rhythm

_DEMO_POOL = {
    # (菜名, 基准分钟, 热量, 蛋白, 碳水, 脂肪, 来源, 质量分)
    "早餐": [
        ("燕麦酸奶杯", 8 * 60 + 5, 380, 22.0, 45.0, 12.0, "自己做（线下买菜）", 84),
        ("鸡蛋三明治", 7 * 60 + 50, 340, 18.0, 38.0, 12.0, "食堂", 76),
        ("豆浆油条", 7 * 60 + 35, 450, 12.0, 58.0, 19.0, "线下买菜", 55),
        ("菜包加茶叶蛋", 7 * 60 + 45, 400, 17.0, 52.0, 13.0, "食堂", 68),
        ("便利店饭团", 8 * 60 + 20, 290, 11.0, 42.0, 8.0, "便利店", 58),
        ("小米粥配茶叶蛋", 8 * 60 + 15, 300, 13.0, 46.0, 7.0, "自己做（线下买菜）", 72),
    ],
    "午餐": [
        ("鸡胸肉糙米饭", 12 * 60 + 15, 620, 45.0, 70.0, 16.0, "食堂", 88),
        ("番茄牛肉面", 12 * 60 + 40, 560, 32.0, 68.0, 14.0, "外卖", 74),
        ("宫保鸡丁盖饭", 12 * 60 + 10, 680, 38.0, 82.0, 22.0, "外卖", 62),
        ("麻辣烫", 12 * 60 + 55, 540, 28.0, 60.0, 20.0, "食堂", 58),
        ("虾仁蔬菜沙拉", 12 * 60 + 25, 430, 30.0, 32.0, 18.0, "食堂", 90),
        ("黄焖鸡米饭", 12 * 60 + 30, 720, 40.0, 88.0, 26.0, "外卖", 60),
    ],
    "晚餐": [
        ("清蒸鱼配时蔬", 18 * 60 + 30, 480, 36.0, 42.0, 16.0, "自己做（线下买菜）", 90),
        ("番茄鸡蛋面", 19 * 60 + 5, 460, 22.0, 62.0, 13.0, "自己做（线下买菜）", 70),
        ("牛肉沙拉", 18 * 60 + 45, 420, 34.0, 28.0, 18.0, "外卖", 86),
        ("香菇滑鸡饭", 18 * 60 + 20, 600, 36.0, 76.0, 18.0, "食堂", 68),
        ("小米粥配小菜", 18 * 60 + 50, 320, 12.0, 52.0, 6.0, "自己做（线下买菜）", 66),
        ("鸡胸肉杂粮饭", 19 * 60 + 15, 520, 42.0, 55.0, 14.0, "自己带", 88),
    ],
    "加餐": [
        ("苹果和坚果", 15 * 60 + 20, 210, 5.0, 25.0, 10.0, "自己带", 78),
        ("无糖酸奶", 16 * 60, 130, 9.0, 14.0, 4.0, "便利店", 80),
        ("蛋白粉", 17 * 60 + 10, 120, 24.0, 4.0, 1.0, "自己带", 74),
        ("香蕉", 15 * 60 + 45, 90, 1.0, 23.0, 0.0, "自己带", 70),
        ("拿铁", 14 * 60 + 30, 150, 6.0, 16.0, 7.0, "咖啡店", 52),
    ],
}
_DEMO_FEAST = ("烧烤拼盘", 21 * 60 + 20, 980, 48.0, 72.0, 52.0, "外卖", 34)
_DEMO_TARGET_KCAL = 1950


def _clamp(v: int, lo: int, hi: int) -> int:
    return max(lo, min(hi, v))


def _fmt_clock(minutes: int) -> str:
    m = _clamp(int(minutes), 5 * 60, 23 * 60 + 55)
    return "%02d:%02d" % (m // 60, m % 60)


def _demo_meal(rnd: random.Random, item, meal_type: str, spread: int) -> dict:
    title, base, cal, p, c, f, src, quality = item
    return {
        "title": title,
        "meal_type": meal_type,
        "time": _fmt_clock(base + rnd.uniform(-spread, spread)),
        "calories": int(round(cal * rnd.uniform(0.87, 1.15))),
        "protein": round(p * rnd.uniform(0.8, 1.2), 1),
        "carbs": round(c * rnd.uniform(0.72, 1.34), 1),
        "fats": round(f * rnd.uniform(0.68, 1.38), 1),
        "source": src,
        "confidence": round(rnd.uniform(0.62, 0.97), 2),
        "status": "auto",
        "_quality": quality,
    }


def demo_day(d: date) -> dict:
    """历史演示数据：同一天永远同一份，但时间点、分量、分数都像人随手吃的。"""
    seed = d.toordinal()
    rnd = random.Random(seed * 1009 + 7)
    # 每隔一阵留一天「未拍照 / 未记录」：用来演示一整天没有记录时长什么样。
    if seed % 11 == 3:
        return {"q": 0, "e": 0, "r": 0, "calories": 0, "protein": 0.0,
                "meals": [], "no_data": True}

    weekend = d.weekday() >= 5
    meals: List[dict] = []

    # 早餐：工作日大概率吃，周末常常睡过去，吃了也拖到十点多。
    if rnd.random() < (0.45 if weekend else 0.86):
        item = rnd.choice(_DEMO_POOL["早餐"])
        base = (10 * 60 + 10) if weekend else item[1]
        meals.append(_demo_meal(rnd, (item[0], base) + tuple(item[2:]), "早餐", 28))

    lunch = rnd.choice(_DEMO_POOL["午餐"])
    if weekend:
        lunch = (lunch[0], 13 * 60 + 5) + tuple(lunch[2:])
    meals.append(_demo_meal(rnd, lunch, "午餐", 38))

    for _ in range(2 if rnd.random() < 0.18 else (1 if rnd.random() < 0.6 else 0)):
        meals.append(_demo_meal(rnd, rnd.choice(_DEMO_POOL["加餐"]), "加餐", 48))

    if rnd.random() < (0.3 if weekend else 0.1):
        # 聚餐：晚饭换成烧烤，吃得晚，中午那顿常常就省了。
        meals.append(_demo_meal(rnd, _DEMO_FEAST, "晚餐", 55))
        if rnd.random() < 0.55:
            meals = [m for m in meals if m["meal_type"] != "午餐"]
    else:
        meals.append(_demo_meal(rnd, rnd.choice(_DEMO_POOL["晚餐"]), "晚餐", 44))

    meals.sort(key=lambda m: m["time"])
    cal = sum(m["calories"] for m in meals) or 1
    q = day_quality(sum(m["_quality"] * m["calories"] for m in meals) / cal,
                    rnd.uniform(-3, 3))
    e = day_energy(cal, _DEMO_TARGET_KCAL)
    hours = sorted(int(m["time"][:2]) + int(m["time"][3:]) / 60 for m in meals)
    r, r_notes = day_rhythm(hours, any(m["meal_type"] == "早餐" for m in meals),
                            len(meals), rnd.uniform(-4, 4))
    for m in meals:
        m.pop("_quality", None)
    return {
        "q": q,
        "e": e,
        "r": r,
        "r_notes": r_notes,
        "calories": cal,
        "protein": round(sum(m["protein"] for m in meals), 1),
        "meals": meals,
    }


def signup_day(user) -> Optional[date]:
    raw = str((user or {}).get("created_at") or "")[:10]
    try:
        return date.fromisoformat(raw)
    except ValueError:
        return None


def day_cell(d: date, today: date, summary: dict, today_meals: int,
             signup: Optional[date] = None) -> dict:
    if d > today:
        # 未来：不可点，也不给分数，避免看起来像"已经算过"。
        return {
            "date": d.isoformat(),
            "day": d.day,
            "weekday": d.weekday(),
            "state": "future",
            "q": -1, "e": -1, "r": -1,
            "calories": 0, "protein": 0, "meals": 0,
            "today": False, "future": True,
        }
    if d == today:
        has_meal = today_meals > 0
        return {
            "date": d.isoformat(),
            "day": d.day,
            "weekday": d.weekday(),
            "state": "recorded" if has_meal else "empty",
            "q": summary["qer"]["q"],
            "e": summary["qer"]["e"],
            "r": summary["qer"]["r"],
            "calories": summary["totals"]["calories"],
            "protein": summary["totals"]["protein"],
            "meals": today_meals,
            "today": True,
            "future": False,
        }
    if signup and d < signup:
        # 注册之前：这天用户还不在，不该有任何分数。
        return {
            "date": d.isoformat(),
            "day": d.day,
            "weekday": d.weekday(),
            "state": "before",
            "q": -1, "e": -1, "r": -1,
            "calories": 0, "protein": 0, "meals": 0,
            "today": False, "future": False,
        }
    demo = demo_day(d)
    if demo.get("no_data"):
        # 未拍照 / 未记录：这天没有任何记录，不该编分数。
        return {
            "date": d.isoformat(),
            "day": d.day,
            "weekday": d.weekday(),
            "state": "empty",
            "q": -1, "e": -1, "r": -1,
            "calories": 0, "protein": 0, "meals": 0,
            "today": False, "future": False,
        }
    return {
        "date": d.isoformat(),
        "day": d.day,
        "weekday": d.weekday(),
        "state": "demo",
        "q": demo["q"],
        "e": demo["e"],
        "r": demo["r"],
        "calories": demo["calories"],
        "protein": demo["protein"],
        "meals": len(demo["meals"]),
        "today": False,
        "future": False,
    }

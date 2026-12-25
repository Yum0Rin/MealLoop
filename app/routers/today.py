"""今日 / 报告 / 日历 / 趋势相关接口。"""

from __future__ import annotations

from datetime import date, datetime, timedelta

from fastapi import APIRouter, HTTPException

from .. import netguard, nutrition_agent
from ..core import db
from ..services import meal_service as svc
from ..services.demo_data import (
    _DEMO_TARGET_KCAL,
    day_cell,
    demo_day,
    signup_day,
)

router = APIRouter()


def _today_json(conn, user):
    meals = svc.get_meals_today(conn, user["id"])
    profile = svc.profile_for(user)
    summary = svc.compute_summary(meals, profile)
    settings = svc.get_settings(conn, user["id"])
    rhythm = svc.rhythm_info(meals)
    # 下一餐建议：按用户今天吃了什么、平时常吃什么来生成；模型不可用时用规则兜底。
    try:
        today_ids = {m["id"] for m in meals}
        history = [
            r for r in svc.recent_meals(conn, user["id"], limit=20)
            if r["id"] not in today_ids
        ]
        suggestion = nutrition_agent.next_meal_suggestion(
            meals, history, user, summary, summary.get("next_move", "")
        )
        summary["next_move"] = suggestion["text"]
        summary["next_move_source"] = suggestion.get("source", "rule")
    except netguard.ModelUnavailable as exc:
        summary["next_move"] = ""
        summary["next_move_source"] = "error"
        summary["next_move_error"] = str(exc)
    except Exception:
        summary["next_move_source"] = "rule"
    qer = summary["qer"]
    vals = [qer["q"], qer["e"], qer["r"]]
    avg = round(sum(vals) / 3)
    balanced = max(vals) - min(vals) <= 2
    weak_key, weak_cn = "", ""
    if not balanced:
        weak_key, weak_cn, _ = min(
            (("Q", "质量", qer["q"]), ("E", "能量", qer["e"]), ("R", "节律", qer["r"])),
            key=lambda x: x[2],
        )
    gap = None
    if (
        settings["ask_enabled"]
        and settings["gap_check_enabled"] == 1
        and settings["gap_dismissed_date"] != db.today_str()
    ):
        gap = svc.find_gap(meals)
    return {
        "user": dict(user),
        "meals": meals,
        "summary": summary,
        "settings": settings,
        "profile": profile,
        "rhythm": rhythm,
        "qer_avg": avg,
        "qer_balanced": balanced,
        "qer_weak_key": weak_key,
        "qer_weak_cn": weak_cn,
        "gap": gap,
        "today_label": date.today().strftime("%m月%d日"),
        "stats": svc.stats(conn, user["id"]),
    }


@router.get("/api/today")
def today_api():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    payload = _today_json(conn, user)
    conn.close()
    return payload


@router.get("/api/insight")
def insight_api():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    meals = svc.get_meals_today(conn, user["id"])
    profile = svc.profile_for(user)
    summary = svc.compute_summary(meals, profile)
    rhythm = svc.rhythm_info(meals)
    today_ids = {m["id"] for m in meals}
    history = [
        r for r in svc.recent_meals(conn, user["id"], limit=20)
        if r["id"] not in today_ids
    ]
    conn.close()
    try:
        return nutrition_agent.daily_insight(meals, history, user, summary, rhythm)
    except netguard.ModelUnavailable as exc:
        return {"structure": "", "timing": "", "source": "error", "error": str(exc)}


@router.get("/api/trend-insight")
def trend_insight_api(days: int = 7):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    meals = svc.get_meals_today(conn, user["id"])
    profile = svc.profile_for(user)
    summary = svc.compute_summary(meals, profile)
    conn.close()

    days = max(7, min(30, days))
    today = date.today()
    week = []
    for i in range(days):
        d = today - timedelta(days=days - 1 - i)
        if d == today:
            item = {"q": summary["qer"]["q"], "e": summary["qer"]["e"], "r": summary["qer"]["r"]}
        else:
            demo = demo_day(d)
            item = {"q": demo["q"], "e": demo["e"], "r": demo["r"]}
        week.append({
            "label": d.strftime("%m/%d"),
            "date": d.isoformat(),
            "weekday": "周" + "一二三四五六日"[d.weekday()],
            **item,
        })
    try:
        return nutrition_agent.trend_insight(week, days, user)
    except netguard.ModelUnavailable as exc:
        return {"summary": "", "weakest": "", "source": "error", "error": str(exc)}


@router.get("/api/meal/{meal_id}")
def meal_api(meal_id: int):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    row = conn.execute(
        "SELECT * FROM meals WHERE id = ? AND user_id = ?", (meal_id, user["id"])
    ).fetchone()
    if not row:
        conn.close()
        raise HTTPException(status_code=404, detail="Meal not found")
    payload = svc.meal_view(conn, row, user)
    payload["user"] = dict(user)
    conn.close()
    return payload


@router.get("/api/metrics")
def metrics_api(days: int = 7, month: str = ""):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    meals = svc.get_meals_today(conn, user["id"])
    profile = svc.profile_for(user)
    summary = svc.compute_summary(meals, profile)
    stats = svc.stats(conn, user["id"])
    conn.close()

    days = max(7, min(30, days))
    today = date.today()
    base = []
    for i in range(days):
        d = today - timedelta(days=days - 1 - i)
        if d == today:
            item = {
                "q": summary["qer"]["q"],
                "e": summary["qer"]["e"],
                "r": summary["qer"]["r"],
                "calories": summary["totals"]["calories"],
                "protein": summary["totals"]["protein"],
                "carbs": summary["totals"]["carbs"],
                "fats": summary["totals"]["fats"],
            }
        else:
            demo = demo_day(d)
            if demo.get("no_data"):
                item = {"q": -1, "e": -1, "r": -1,
                        "calories": 0, "protein": 0, "carbs": 0, "fats": 0}
            else:
                item = {
                    "q": demo["q"], "e": demo["e"], "r": demo["r"],
                    "calories": demo["calories"],
                    "protein": demo["protein"],
                    "carbs": round(sum(m["carbs"] for m in demo["meals"]), 1),
                    "fats": round(sum(m["fats"] for m in demo["meals"]), 1),
                }
        base.append(item)

    values = [item[k] for item in base for k in ("q", "e", "r")]
    vmin, vmax = min(values), max(values)
    pad = max(2, round((vmax - vmin) * 0.25))
    scale_min = max(0, vmin - pad)
    scale_max = min(100, vmax + pad)
    if scale_max - scale_min < 8:
        grow = 8 - (scale_max - scale_min)
        scale_min = max(0, scale_min - grow // 2)
        scale_max = min(100, scale_min + 8)
    span = max(scale_max - scale_min, 1)

    week = []
    tg = summary["targets"]
    # 目标里没有单独的热量项，按 4/4/9 由三大营养素推出来。
    tcal = int(round(tg.get("protein", 0) * 4 + tg.get("carbs", 0) * 4 + tg.get("fats", 0) * 9))
    for i, item in enumerate(base):
        d = today - timedelta(days=days - 1 - i)
        if d == today:
            day_meals = [
                {"time": (m.get("eaten_at") or "")[-5:]} for m in meals
            ]
        else:
            day_meals = demo_day(d).get("meals") or []
        times = [m.get("time") for m in day_meals if m.get("time")]
        first_min = last_min = -1
        if times:
            def _to_min(t: str) -> int:
                try:
                    h, mi = t.split(":")[:2]
                    return int(h) * 60 + int(mi)
                except (ValueError, AttributeError):
                    return -1
            mins = sorted(v for v in (_to_min(t) for t in times) if v >= 0)
            if mins:
                first_min, last_min = mins[0], mins[-1]
        week.append({
            "label": d.strftime("%m/%d"),
            "weekday": "周" + "一二三四五六日"[d.weekday()],
            "date": d.isoformat(),
            **item,
            "target_calories": tcal,
            "target_protein": tg.get("protein", 0),
            "target_carbs": tg.get("carbs", 0),
            "target_fats": tg.get("fats", 0),
            "first_min": first_min,
            "last_min": last_min,
            "meal_count": len(day_meals),
        })

    first = today.replace(day=1)
    if month:
        try:
            y, m = month.split("-")
            first = date(int(y), int(m), 1)
        except (ValueError, TypeError):
            first = today.replace(day=1)
    next_month = (first + timedelta(days=32)).replace(day=1)
    month_cells = []
    d = first
    while d < next_month:
        month_cells.append(day_cell(d, today, summary, len(meals), signup_day(user)))
        d += timedelta(days=1)

    hour_hist = [0] * 24
    for i in range(days):
        d = today - timedelta(days=days - 1 - i)
        if d == today:
            times = [(m.get("eaten_at") or "")[-5:] for m in meals]
        else:
            demo = demo_day(d)
            times = [] if demo.get("no_data") else [m["time"] for m in demo["meals"]]
        for t in times:
            try:
                hour_hist[int(str(t).split(":")[0])] += 1
            except (ValueError, IndexError):
                pass
    total_hits = sum(hour_hist)
    peak_hour = hour_hist.index(max(hour_hist)) if total_hits else 0
    peak_count = hour_hist[peak_hour] if total_hits else 0
    part_ranges = {"凌晨": range(0, 6), "上午": range(6, 12),
                   "下午": range(12, 18), "晚上": range(18, 24)}
    hour_parts = {name: (round(sum(hour_hist[h] for h in rng) / total_hits * 100)
                         if total_hits else 0)
                  for name, rng in part_ranges.items()}

    return {
        "week": week,
        "days": days,
        "month": month_cells,
        "month_label": f"{first.year} 年 {first.month} 月",
        "scale_min": scale_min,
        "scale_max": scale_max,
        "scale_mid": round((scale_min + scale_max) / 2),
        "span": span,
        "stats": stats,
        "hour_hist": hour_hist,
        "hour_peak": {"hour": peak_hour, "count": peak_count,
                      "pct": round(peak_count / total_hits * 100) if total_hits else 0},
        "hour_parts": hour_parts,
    }


@router.get("/api/day/{day_str}")
def day_api(day_str: str):
    try:
        d = datetime.strptime(day_str, "%Y-%m-%d").date()
    except ValueError:
        raise HTTPException(status_code=400, detail="日期格式不对")
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    signup = signup_day(user)
    if d > date.today():
        conn.close()
        raise HTTPException(status_code=400, detail="还没到这天")
    if signup and d < signup:
        conn.close()
        return {
            "date": d.isoformat(),
            "demo": False,
            "state": "before",
            "summary": {"calories": 0, "protein": 0, "carbs": 0, "fats": 0,
                        "qer": {"q": 0, "e": 0, "r": 0}},
            "meals": [],
        }
    if d == date.today():
        meals = svc.get_meals_today(conn, user["id"])
        profile = svc.profile_for(user)
        summary = svc.compute_summary(meals, profile)
        out = {
            "date": d.isoformat(),
            "demo": False,
            "state": "recorded" if meals else "empty",
            "summary": {
                "calories": summary["totals"]["calories"],
                "protein": summary["totals"]["protein"],
                "carbs": summary["totals"]["carbs"],
                "fats": summary["totals"]["fats"],
                "qer": summary["qer"],
            },
            "meals": [
                {
                    "id": m["id"],
                    "title": m["title"],
                    "meal_type": m.get("meal_type") or "",
                    "time": (m["eaten_at"] or "")[-5:],
                    "calories": m["calories"],
                    "protein": m["protein"],
                    "carbs": m["carbs"],
                    "fats": m["fats"],
                    "source": m.get("source") or "",
                }
                for m in meals
            ],
        }
    else:
        demo = demo_day(d)
        if demo.get("no_data"):
            out = {
                "date": d.isoformat(),
                "demo": False,
                "state": "empty",
                "summary": {"calories": 0, "protein": 0, "carbs": 0, "fats": 0,
                            "qer": {"q": 0, "e": 0, "r": 0}},
                "meals": [],
            }
            conn.close()
            return out
        out = {
            "date": d.isoformat(),
            "demo": True,
            "state": "demo",
            "summary": {
                "calories": demo["calories"],
                "protein": demo["protein"],
                "carbs": round(sum(m["carbs"] for m in demo["meals"]), 1),
                "fats": round(sum(m["fats"] for m in demo["meals"]), 1),
                "qer": {"q": demo["q"], "e": demo["e"], "r": demo["r"]},
            },
            "meals": demo["meals"],
        }
    conn.close()
    return out

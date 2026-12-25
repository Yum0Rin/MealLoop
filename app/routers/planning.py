"""目标 / 引导 / 计划 / 预设 / 训练日 / 画像接口。"""

from __future__ import annotations

import json
from datetime import date, datetime

from fastapi import APIRouter, HTTPException

from ..core import db
from ..schemas.models import (
    OnboardingIn,
    PlanIn,
    PresetIn,
    ProfileIn,
    TrainingDayIn,
)
from ..services import meal_service as svc

router = APIRouter()


@router.get("/api/goals")
def goals_api():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    conn.close()
    profile = svc.profile_for(user)
    tg = profile["targets"]
    kcal = int(round(tg["protein"] * 4 + tg["carbs"] * 4 + tg["fats"] * 9))
    return {
        "constraint": profile["constraint"],
        "label": profile["label"],
        "hint": profile["hint"],
        "targets": tg,
        "calories": kcal,
        "is_training_day": profile["is_training_day"],
        "base": svc.BASE_TARGETS,
        "rhythm": profile["meal_rhythm"],
    }


@router.get("/api/onboarding/plan")
def onboarding_plan(sex: str = "male", age: int = 24, height: float = 175,
                    weight: float = 70, activity: str = "light", goal: str = "none"):
    return svc.compute_targets(sex, age, height, weight, activity, goal)


@router.post("/api/onboarding")
def onboarding_save(payload: OnboardingIn):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    plan = svc.compute_targets(payload.sex, payload.age, payload.height,
                               payload.weight, payload.activity, payload.goal)
    kcal = payload.calories or plan["calories"]
    protein = payload.protein or plan["protein"]
    carbs = payload.carbs or plan["carbs"]
    fats = payload.fats or plan["fats"]
    conn.execute(
        """UPDATE users SET sex=?, age=?, height_cm=?, weight_kg=?, activity=?,
           food_sources=?, dining_scene=?, meal_rhythm=?, health_constraint=?,
           target_calories=?, target_protein=?, target_carbs=?, target_fats=?
           WHERE id=?""",
        (payload.sex, payload.age, payload.height, payload.weight, payload.activity,
         json.dumps(payload.food_sources, ensure_ascii=False), payload.dining_scene,
         payload.meal_rhythm, payload.goal,
         int(kcal), float(protein), float(carbs), float(fats), user["id"]),
    )
    conn.commit()
    conn.close()
    return {"ok": True, "targets": {"calories": int(kcal), "protein": protein,
                                    "carbs": carbs, "fats": fats},
            "plan": plan}


@router.get("/api/plan")
def plan_get_api():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    conn.close()
    try:
        plan = json.loads(user.get("plan_json") or "{}")
    except (ValueError, TypeError):
        plan = {}
    profile = svc.profile_for(user)
    defaults = svc.compute_plan_defaults(
        user.get("sex"), user.get("age"), user.get("height_cm"),
        user.get("weight_kg"), user.get("activity"),
        user.get("health_constraint"))
    today_key = ""
    if plan.get("mode") in ("training_rest", "cycle") and len(plan.get("week") or []) == 7:
        today_key = plan["week"][date.today().weekday()]
    return {
        "plan": plan,
        "defaults": defaults,
        "today_key": today_key,
        "weekday": date.today().weekday(),
        "targets_today": profile["targets"],
        "weight": user.get("weight_kg") or 0,
        "goal": user.get("health_constraint") or "none",
    }


@router.post("/api/plan")
def plan_save_api(payload: PlanIn):
    if payload.mode not in ("simple", "training_rest", "cycle"):
        raise HTTPException(status_code=400, detail="模式不对")
    if payload.mode != "simple":
        if len(payload.week) != 7:
            raise HTTPException(status_code=400, detail="一周要 7 天")
        allowed = {"train", "rest"} if payload.mode == "training_rest" else {"high", "mid", "low"}
        if any(k not in allowed for k in payload.week):
            raise HTTPException(status_code=400, detail="日类型不对")
        if not payload.days:
            raise HTTPException(status_code=400, detail="缺少目标")
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    plan = {
        "mode": payload.mode,
        "week": payload.week,
        "days": payload.days,
        "cycle_weeks": max(1, min(12, payload.cycle_weeks)),
        "start_date": payload.start_date or date.today().isoformat(),
    }
    conn.execute("UPDATE users SET plan_json=? WHERE id=?",
                 (json.dumps(plan, ensure_ascii=False), user["id"]))
    conn.commit()
    conn.close()
    return {"ok": True, "plan": plan}


@router.get("/api/presets")
def presets_list_api():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    rows = conn.execute(
        "SELECT id, name, created_at FROM presets WHERE user_id=? ORDER BY id DESC",
        (user["id"],)).fetchall()
    conn.close()
    return {"presets": [dict(r) for r in rows]}


@router.post("/api/presets")
def presets_save_api(payload: PresetIn):
    name = (payload.name or "").strip()[:20]
    if not name:
        raise HTTPException(status_code=400, detail="给预设起个名字")
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    plan_json = user.get("plan_json") or "{}"
    conn.execute(
        "INSERT INTO presets (user_id, name, plan_json, created_at) VALUES (?, ?, ?, ?)",
        (user["id"], name, plan_json, datetime.now().strftime("%Y-%m-%d %H:%M:%S")))
    conn.commit()
    conn.close()
    return {"ok": True}


@router.post("/api/presets/{preset_id}/apply")
def presets_apply_api(preset_id: int):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    row = conn.execute("SELECT plan_json FROM presets WHERE id=? AND user_id=?",
                       (preset_id, user["id"])).fetchone()
    if not row:
        conn.close()
        raise HTTPException(status_code=404, detail="预设不存在")
    conn.execute("UPDATE users SET plan_json=? WHERE id=?", (row["plan_json"], user["id"]))
    conn.commit()
    conn.close()
    return {"ok": True}


@router.post("/api/presets/{preset_id}/delete")
def presets_delete_api(preset_id: int):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    conn.execute("DELETE FROM presets WHERE id=? AND user_id=?", (preset_id, user["id"]))
    conn.commit()
    conn.close()
    return {"ok": True}


@router.post("/api/training-day")
def training_day_api(payload: TrainingDayIn):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    conn.execute(
        "UPDATE users SET training_day = ? WHERE id = ?",
        (1 if payload.training_day else 0, user["id"]),
    )
    conn.commit()
    conn.close()
    return {"ok": True, "training_day": payload.training_day}


@router.post("/api/profile")
def profile_api(payload: ProfileIn):
    if payload.health_constraint not in {"none", "low_fat", "low_sugar", "muscle"}:
        raise HTTPException(status_code=400, detail="Invalid health_constraint")
    if payload.meal_rhythm not in {"regular", "small_meals", "flexible"}:
        raise HTTPException(status_code=400, detail="Invalid meal_rhythm")
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    conn.execute(
        "UPDATE users SET health_constraint = ?, meal_rhythm = ? WHERE id = ?",
        (payload.health_constraint, payload.meal_rhythm, user["id"]),
    )
    conn.commit()
    conn.close()
    return {
        "ok": True,
        "health_constraint": payload.health_constraint,
        "meal_rhythm": payload.meal_rhythm,
    }

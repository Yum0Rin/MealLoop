"""餐次相关接口：图片识别、落库、反馈、编辑、撤回、漏记补记。"""

from __future__ import annotations

import json
import re
from datetime import datetime

from fastapi import APIRouter, File, Form, HTTPException, UploadFile
from fastapi.responses import JSONResponse

from .. import fooddb, netguard, nutrition_agent
from ..core import db
from ..qer import meal_scores
from ..schemas.models import (
    FeedbackIn,
    GapIn,
    ImageMealIn,
    MealEditIn,
    MealNewIn,
    UndoIn,
)
from ..services import meal_service as svc
from ..services import recognition

router = APIRouter()


# ---------------------------------------------------------------- 图片识别

@router.post("/api/recognize")
async def recognize_api(file: UploadFile = File(...), kind: str = Form(...)):
    """上传一张图片，按 kind 走对应识别通道，返回结构化预览（不落库）。"""
    data = await file.read(recognition.MAX_IMAGE_BYTES + 1)
    try:
        return recognition.recognize_image(kind, data, file.content_type or "")
    except recognition.ImageValidationError as exc:
        raise HTTPException(status_code=400, detail=str(exc))


# ---------------------------------------------------------------- 餐次落库

@router.post("/api/meals/new")
def meal_new_api(payload: MealNewIn):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    title = (payload.title or "").strip()
    if not title:
        conn.close()
        raise HTTPException(status_code=400, detail="请先写吃了什么")
    added = svc.insert_manual_meal(
        conn, user, title, payload.meal_type, payload.eaten_time, payload.source,
        payload.calories, payload.protein, payload.carbs, payload.fats,
        confidence=payload.confidence if payload.confidence is not None else 1.0,
        items=payload.items,
        uncertainty=payload.uncertainty,
        image_kind=payload.image_kind,
        recognition_source=payload.recognition_source,
        status="manual",
    )
    conn.close()
    return {"ok": True, "meal_id": added["meal_id"]}


def _items_totals(items):
    cal = 0
    pro = carb = fat = 0.0
    for it in items or []:
        if not isinstance(it, dict):
            continue
        try:
            cal += int(round(float(it.get("calories") or 0)))
            pro += float(it.get("protein") or 0)
            carb += float(it.get("carbs") or 0)
            fat += float(it.get("fats") or 0)
        except (TypeError, ValueError):
            continue
    return cal, round(pro, 1), round(carb, 1), round(fat, 1)


@router.post("/api/meals/from-image")
def meal_from_image_api(payload: ImageMealIn):
    """把一次图片识别的预览（可经用户修正）确认写入餐次。"""
    kind = (payload.kind or "").strip().lower()
    if kind not in ("receipt", "food"):
        raise HTTPException(status_code=400, detail="kind 只能是 receipt 或 food")
    title = (payload.title or "").strip()
    if not title:
        raise HTTPException(status_code=400, detail="请先确认菜名")

    items = payload.items or []
    cal = payload.calories
    pro, carb, fat = payload.protein, payload.carbs, payload.fats
    if cal is None:
        if not items:
            raise HTTPException(status_code=400, detail="缺少营养数据：请先识别或手动填写热量")
        cal = _items_totals(items)[0]
        if cal <= 0:
            raise HTTPException(status_code=400, detail="缺少营养数据：请先识别或手动填写热量")
    if pro is None or carb is None or fat is None:
        _, s_pro, s_carb, s_fat = _items_totals(items)
        pro = s_pro if pro is None else pro
        carb = s_carb if carb is None else carb
        fat = s_fat if fat is None else fat

    eaten_time = (payload.eaten_time or "").strip() or datetime.now().strftime("%H:%M")
    meal_type = (payload.meal_type or "").strip()
    if meal_type not in {"早餐", "午餐", "晚餐", "加餐"}:
        meal_type = recognition.meal_type_for_hour(int(svc.clock_hour(eaten_time)))
    dining_source = (payload.dining_source or "").strip()
    if not dining_source:
        dining_source = "收据识别" if kind == "receipt" else "照片识别"

    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    added = svc.insert_manual_meal(
        conn, user, title, meal_type, eaten_time, dining_source,
        cal, pro, carb, fat,
        confidence=payload.confidence,
        items=items,
        uncertainty=payload.uncertainty,
        image_kind="receipt" if kind == "receipt" else "food_photo",
        recognition_source=payload.recognition_source or "model",
        status="auto",
    )
    row = conn.execute("SELECT * FROM meals WHERE id = ?", (added["meal_id"],)).fetchone()
    conn.close()
    meal = svc.meal_dict(row) if row else None
    show_ask = bool(
        meal and (meal.get("confidence", 1.0) < 0.75 or meal.get("uncertainty"))
    )
    return {
        "ok": True,
        "meal_id": added["meal_id"],
        "show_ask": show_ask,
        "meal": meal,
    }


# ---------------------------------------------------------------- 反馈 / 编辑 / 撤回

@router.post("/api/feedback")
def feedback_api(payload: FeedbackIn):
    if payload.action not in {"confirm", "deny", "skip_today", "accept_estimate"}:
        raise HTTPException(status_code=400, detail="Invalid action")

    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    meal = conn.execute(
        "SELECT * FROM meals WHERE id = ? AND user_id = ?",
        (payload.meal_id, user["id"]),
    ).fetchone()
    if not meal:
        conn.close()
        raise HTTPException(status_code=404, detail="Meal not found")

    today = db.today_str()
    corrected = (payload.corrected_title or "").strip()

    if payload.action == "deny" and not corrected:
        conn.close()
        return JSONResponse(
            status_code=400,
            content={"ok": False, "message": "请选择或输入它实际是什么。"},
        )

    fb_cur = conn.execute(
        "INSERT INTO feedback (meal_id, user_id, action, corrected_title, corrected_items, created_at) VALUES (?, ?, ?, ?, '', ?)",
        (payload.meal_id, user["id"], payload.action, corrected, db.now_str()),
    )
    feedback_id = fb_cur.lastrowid
    settings_row = conn.execute(
        "SELECT * FROM settings WHERE user_id = ?", (user["id"],)
    ).fetchone()

    if payload.action == "confirm":
        conn.execute(
            "UPDATE meals SET status = 'confirmed' WHERE id = ?", (payload.meal_id,)
        )
        message = "已确认，谢谢你的反馈。"
    elif payload.action == "deny":
        raw_items = json.loads(meal["items"] or "[]")
        for it in raw_items:
            if isinstance(it, dict):
                it["confidence"] = 0.95
        if len(raw_items) == 1 and isinstance(raw_items[0], dict):
            raw_items[0]["name"] = corrected
        new_nutrition = None
        if meal["texture"] == "filled":
            for key, vals in svc.FILLING_NUTRITION.items():
                if key in corrected:
                    new_nutrition = vals
                    break
        if new_nutrition:
            conn.execute(
                "UPDATE meals SET title = ?, status = 'corrected', confidence = 0.95, items = ?,"
                " calories = ?, protein = ?, carbs = ?, fats = ? WHERE id = ?",
                (
                    corrected,
                    json.dumps(raw_items, ensure_ascii=False),
                    new_nutrition["calories"],
                    new_nutrition["protein"],
                    new_nutrition["carbs"],
                    new_nutrition["fats"],
                    payload.meal_id,
                ),
            )
        else:
            conn.execute(
                "UPDATE meals SET title = ?, status = 'corrected', confidence = 0.95, items = ? WHERE id = ?",
                (corrected, json.dumps(raw_items, ensure_ascii=False), payload.meal_id),
            )
        message = f"已记住：{corrected}。下次类似情况会少问或不问。"
    elif payload.action == "accept_estimate":
        conn.execute(
            "UPDATE meals SET status = 'estimated', confidence = 0.70 WHERE id = ?",
            (payload.meal_id,),
        )
        message = "已按平均值估算，不再追问这餐。"
    else:
        conn.execute(
            "UPDATE settings SET skip_date = ?, updated_at = ? WHERE user_id = ?",
            (today, db.now_str(), user["id"]),
        )
        message = "今天不再问了。"

    if payload.action == "skip_today":
        undo_kind = "settings"
        undo_payload = json.dumps(
            {"skip_date": settings_row["skip_date"] if settings_row else ""},
            ensure_ascii=False,
        )
    else:
        undo_kind = "meal"
        undo_payload = json.dumps(dict(meal), ensure_ascii=False)
    conn.execute(
        "INSERT INTO undo_log (user_id, meal_id, feedback_id, kind, payload, created_at) VALUES (?, ?, ?, ?, ?, ?)",
        (user["id"], payload.meal_id, feedback_id, undo_kind, undo_payload, db.now_str()),
    )
    conn.commit()
    conn.close()
    return {"ok": True, "message": message}


@router.post("/api/meal-edit")
def meal_edit_api(payload: MealEditIn):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    row = conn.execute(
        "SELECT * FROM meals WHERE id = ? AND user_id = ?",
        (payload.meal_id, user["id"]),
    ).fetchone()
    if not row:
        conn.close()
        raise HTTPException(status_code=404, detail="Meal not found")
    meal = dict(row)

    allowed = {"calories", "protein", "carbs", "fats", "source",
               "item_name", "item_portion", "item_add", "item_remove"}
    if payload.field not in allowed:
        conn.close()
        raise HTTPException(status_code=400, detail="Invalid field")

    value = (payload.value or "").strip()
    if not value and payload.field != "item_remove":
        conn.close()
        return JSONResponse(
            status_code=400,
            content={"ok": False, "message": "不能空着。"},
        )

    conn.execute(
        "INSERT INTO undo_log (user_id, meal_id, feedback_id, kind, payload, created_at) VALUES (?, ?, 0, 'meal', ?, ?)",
        (
            user["id"],
            payload.meal_id,
            json.dumps(meal, ensure_ascii=False),
            db.now_str(),
        ),
    )

    message = "已改好。"
    if payload.field in {"calories", "protein", "carbs", "fats"}:
        try:
            num = float(value)
        except ValueError:
            conn.rollback()
            conn.close()
            return JSONResponse(
                status_code=400,
                content={"ok": False, "message": "这里要填数字。"},
            )
        limits = {
            "calories": (0, 3000),
            "protein": (0, 300),
            "carbs": (0, 500),
            "fats": (0, 300),
        }
        lo, hi = limits[payload.field]
        num = max(lo, min(num, hi))
        if payload.field == "calories":
            num = int(round(num))
        conn.execute(
            f"UPDATE meals SET {payload.field} = ?, status = 'corrected', confidence = 1.0 WHERE id = ?",
            (num, payload.meal_id),
        )
        updated = {
            "calories": meal["calories"],
            "protein": float(meal["protein"] or 0),
            "carbs": float(meal["carbs"] or 0),
            "fats": float(meal["fats"] or 0),
        }
        updated[payload.field] = num
        q, e, r = svc.manual_qer(
            int(updated["calories"]),
            updated["protein"],
            updated["carbs"],
            updated["fats"],
            meal.get("meal_type") or "",
            svc.clock_hour(meal.get("eaten_at")),
            meal.get("source") or "",
        )
        conn.execute(
            "UPDATE meals SET qer_quality = ?, qer_energy = ?, qer_rhythm = ? WHERE id = ?",
            (q, e, r, payload.meal_id),
        )
    elif payload.field == "source":
        if value not in {"自己做", "食堂", "饭店", "外卖", "其他"}:
            conn.rollback()
            conn.close()
            return JSONResponse(
                status_code=400,
                content={"ok": False, "message": "这个场景不认识。"},
            )
        conn.execute(
            "UPDATE meals SET source = ?, status = 'corrected', confidence = 1.0 WHERE id = ?",
            (value, payload.meal_id),
        )
        message = "场景改成「" + value + "」了。"
    else:
        items = json.loads(meal["items"] or "[]")
        if payload.field == "item_add":
            # 支持「蛋白粉 30g」「一根香蕉」这类写法；没写份量就按常见一份。
            m = re.match(
                r"^(.*?)[\s,，]*(\d+(?:\.\d+)?\s*(?:g|克|ml|毫升|个|份|杯|碗|片|勺|颗|只|块))$",
                value,
                re.IGNORECASE,
            )
            if m and m.group(1).strip():
                new_name, new_portion = m.group(1).strip(), m.group(2).strip()
            else:
                new_name, new_portion = value, "1 份"
            items.append({"name": new_name, "portion": new_portion, "confidence": 1.0})
        else:
            idx = payload.item_index
            if idx is None or not (0 <= idx < len(items)):
                conn.rollback()
                conn.close()
                return JSONResponse(
                    status_code=400,
                    content={"ok": False, "message": "找不到这条食材。"},
                )
            if payload.field == "item_remove":
                if len(items) <= 1:
                    conn.rollback()
                    conn.close()
                    return JSONResponse(
                        status_code=400,
                        content={"ok": False,
                                 "message": "只剩这一样了。整餐不要的话，用上面的「撤回」。"},
                    )
                removed = items.pop(idx)
                message = "已删掉「" + (removed.get("name") or "这一项") + "」。"
            else:
                key = "name" if payload.field == "item_name" else "portion"
                items[idx][key] = value

        # 名称或份量变了，默认营养值也跟着重算；离线库不认识的交给内置智能体按习惯估。
        recalc = nutrition_agent.compute_items_with_agent(
            items,
            svc.recent_meals(conn, user["id"], exclude_id=payload.meal_id),
            user,
        )
        if recalc["matched"] or recalc.get("unknown"):
            q2, e2, r2 = svc.manual_qer(
                recalc["calories"], recalc["protein"], recalc["carbs"], recalc["fats"],
                meal.get("meal_type") or "",
                svc.clock_hour(meal.get("eaten_at")),
                meal.get("source") or "",
            )
            conn.execute(
                """
                UPDATE meals
                   SET items = ?, calories = ?, protein = ?, carbs = ?, fats = ?,
                       qer_quality = ?, qer_energy = ?, qer_rhythm = ?,
                       status = 'corrected', confidence = 1.0
                 WHERE id = ?
                """,
                (
                    json.dumps(items, ensure_ascii=False),
                    recalc["calories"],
                    recalc["protein"],
                    recalc["carbs"],
                    recalc["fats"],
                    q2, e2, r2,
                    payload.meal_id,
                ),
            )
        else:
            conn.execute(
                "UPDATE meals SET items = ?, status = 'corrected', confidence = 1.0 WHERE id = ?",
                (json.dumps(items, ensure_ascii=False), payload.meal_id),
            )
        if payload.field == "item_name" and len(items) == 1:
            conn.execute(
                "UPDATE meals SET title = ? WHERE id = ?",
                (value, payload.meal_id),
            )
        message = nutrition_agent.summary_note(recalc)

    conn.commit()
    conn.close()
    return {"ok": True, "message": message}


@router.post("/api/undo")
def undo_api(payload: UndoIn):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    query = "SELECT * FROM undo_log WHERE user_id = ?"
    params = [user["id"]]
    if payload.meal_id:
        query += " AND meal_id = ?"
        params.append(payload.meal_id)
    query += " ORDER BY id DESC LIMIT 1"
    row = conn.execute(query, tuple(params)).fetchone()
    if not row:
        conn.close()
        return JSONResponse(
            status_code=404,
            content={"ok": False, "message": "没有可以撤回的操作了。"},
        )
    data = json.loads(row["payload"] or "{}")
    if row["kind"] == "meal":
        cols = [
            "title", "source", "texture", "uncertainty", "confidence",
            "calories", "protein", "carbs", "fats",
            "qer_quality", "qer_energy", "qer_rhythm", "items", "status",
        ]
        sets = ", ".join(f"{c} = ?" for c in cols)
        conn.execute(
            f"UPDATE meals SET {sets} WHERE id = ? AND user_id = ?",
            [data.get(c) for c in cols] + [row["meal_id"], user["id"]],
        )
    elif row["kind"] == "settings":
        conn.execute(
            "UPDATE settings SET skip_date = ?, updated_at = ? WHERE user_id = ?",
            (data.get("skip_date", ""), db.now_str(), user["id"]),
        )
    if row["feedback_id"]:
        conn.execute("DELETE FROM feedback WHERE id = ?", (row["feedback_id"],))
    conn.execute("DELETE FROM undo_log WHERE id = ?", (row["id"],))
    conn.commit()
    conn.close()
    return {"ok": True, "message": "已撤回，回到刚才那一步。", "meal_id": row["meal_id"]}


# ---------------------------------------------------------------- 漏记补记

@router.post("/api/gap")
def gap_api(payload: GapIn):
    if payload.action not in {"none", "drink", "snack", "fruit", "other"}:
        raise HTTPException(status_code=400, detail="Invalid action")
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    today = db.today_str()

    if payload.action == "none":
        conn.execute(
            "UPDATE settings SET gap_dismissed_date = ?, updated_at = ? WHERE user_id = ?",
            (today, db.now_str(), user["id"]),
        )
        conn.commit()
        conn.close()
        return {"ok": True, "message": "已跳过今天的漏记检查。"}

    meals = svc.get_meals_today(conn, user["id"])
    gap = svc.find_gap(meals)
    if not gap:
        conn.close()
        raise HTTPException(status_code=400, detail="今天没有检测到明显空档")

    if payload.action == "other":
        title = (payload.title or "").strip()
        if not title:
            conn.close()
            return JSONResponse(
                status_code=400,
                content={"ok": False, "message": "先写一下吃了什么。"},
            )
        title_out = title
        confidence = 1.0
        estimate = fooddb.match(title, "1 份", allow_online=False)
        if estimate["matched"]:
            portion = f"{estimate['grams']}g"
            calories = estimate["calories"]
            protein = estimate["protein"]
            carbs = estimate["carbs"]
            fats = estimate["fats"]
        else:
            guess = nutrition_agent.estimate_meal(
                {"title": title, "source": "补记（手动）", "texture": "solid",
                 "confidence": 0.4, "calories": 0, "protein": 0, "carbs": 0,
                 "fats": 0, "items": []},
                svc.recent_meals(conn, user["id"]),
                user,
            )
            portion = "手动补记"
            calories, protein, carbs, fats = (
                guess["calories"], guess["protein"], guess["carbs"], guess["fats"]
            )
        q, e, r = svc.manual_qer(calories, protein, carbs, fats, "加餐",
                                 svc.clock_hour(gap["mid"]), "补记（手动）")
        source = "补记（手动）"
        status = "manual"
    else:
        food = svc.GAP_FOODS[payload.action]
        title_out = food["title"]
        portion = food["portion"]
        confidence = 0.92
        calories, protein, carbs, fats = (
            food["calories"],
            food["protein"],
            food["carbs"],
            food["fats"],
        )
        q, e, r = meal_scores(calories, protein, carbs, fats, "加餐",
                              svc.clock_hour(gap["mid"]), "补记（零碎食物）")
        source = "补记（零碎食物）"
        status = "confirmed"

    items = json.dumps(
        [{"name": title_out, "portion": portion, "confidence": confidence}],
        ensure_ascii=False,
    )
    conn.execute(
        """
        INSERT INTO meals
          (user_id, eaten_at, meal_type, title, source, texture, uncertainty,
           confidence, calories, protein, carbs, fats, qer_quality, qer_energy,
           qer_rhythm, items, status, created_at)
        VALUES (?, ?, '加餐', ?, ?, 'solid', '', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (
            user["id"],
            f"{today} {gap['mid']}",
            title_out,
            source,
            confidence,
            calories,
            protein,
            carbs,
            fats,
            q,
            e,
            r,
            items,
            status,
            db.now_str(),
        ),
    )
    conn.execute(
        "UPDATE settings SET gap_dismissed_date = ?, updated_at = ? WHERE user_id = ?",
        (today, db.now_str(), user["id"]),
    )
    conn.commit()
    conn.close()
    return {"ok": True, "message": f"已补记：{title_out}，报告已更新。"}

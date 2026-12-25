"""设置 / 统计 / 导出 / 重置 / 健康检查接口。"""

from __future__ import annotations

import csv
import io as _io

from fastapi import APIRouter, HTTPException
from fastapi.responses import JSONResponse, Response

from .. import netguard
from ..core import config, db
from ..schemas.models import SettingsIn
from ..services import meal_service as svc

router = APIRouter()


@router.get("/api/settings")
def settings_get_api():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    settings = svc.get_settings(conn, user["id"])
    stats = svc.stats(conn, user["id"])
    conn.close()
    return {"user": dict(user), "settings": settings, "stats": stats}


@router.post("/api/settings")
def settings_api(payload: SettingsIn):
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    limit = max(0, min(int(payload.ask_daily_limit), 3))
    conn.execute(
        "UPDATE settings SET ask_enabled = ?, ask_daily_limit = ?, gap_check_enabled = ?, updated_at = ? WHERE user_id = ?",
        (
            1 if payload.ask_enabled else 0,
            limit,
            1 if payload.gap_check_enabled else 0,
            db.now_str(),
            user["id"],
        ),
    )
    conn.commit()
    conn.close()
    return {
        "ok": True,
        "ask_enabled": payload.ask_enabled,
        "ask_daily_limit": limit,
        "gap_check_enabled": payload.gap_check_enabled,
    }


@router.get("/api/stats")
def stats_api():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    stats = svc.stats(conn, user["id"])
    conn.close()
    return stats


@router.get("/api/export.csv")
def export_csv():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    rows = conn.execute(
        "SELECT * FROM meals WHERE user_id = ? ORDER BY eaten_at", (user["id"],)
    ).fetchall()
    conn.close()
    out = _io.StringIO()
    writer = csv.writer(out)
    writer.writerow(
        [
            "date",
            "time",
            "meal_type",
            "title",
            "source",
            "calories",
            "protein_g",
            "carbs_g",
            "fats_g",
            "qer_quality",
            "qer_energy",
            "qer_rhythm",
            "confidence",
            "status",
        ]
    )
    for r in rows:
        m = svc.meal_dict(r)
        writer.writerow(
            [
                m["date"],
                m["time"],
                m["meal_type"],
                m["title"],
                m["source"],
                m["calories"],
                m["protein"],
                m["carbs"],
                m["fats"],
                m["qer_quality"],
                m["qer_energy"],
                m["qer_rhythm"],
                m["confidence"],
                m["status"],
            ]
        )
    return Response(
        content="\ufeff" + out.getvalue(),
        media_type="text/csv; charset=utf-8",
        headers={
            "Content-Disposition": "attachment; filename=mealloop-export.csv"
        },
    )


@router.get("/api/export.json")
def export_json():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    meal_rows = conn.execute(
        "SELECT * FROM meals WHERE user_id = ? ORDER BY eaten_at", (user["id"],)
    ).fetchall()
    feedback_rows = conn.execute(
        "SELECT * FROM feedback WHERE user_id = ? ORDER BY created_at",
        (user["id"],),
    ).fetchall()
    conn.close()
    return JSONResponse(
        {
            "exported_at": db.now_str(),
            "profile": svc.profile_for(user),
            "meals": [svc.meal_dict(r) for r in meal_rows],
            "feedback": [dict(r) for r in feedback_rows],
        }
    )


@router.post("/api/reset-demo")
def reset_demo_api():
    # 云端形态：重置会清掉共享演示数据，必须有口令才能调。
    if netguard.STRICT_MODEL and not netguard.TOKEN:
        raise HTTPException(status_code=503,
                            detail="云端模式必须配置 MEALLOOP_TOKEN 才能重置演示数据")
    db.reset_demo()
    return {"ok": True, "message": "演示数据已重置。"}


@router.get("/health")
def health():
    return {
        "ok": True,
        "service": "meal-loop",
        "time": db.now_str(),
        "model": netguard.model_status(),
        "recognition": config.recognition_status(),
    }

"""对话问答接口。"""

from __future__ import annotations

import json
from datetime import date, datetime

from fastapi import APIRouter, HTTPException

from .. import ask_agent, netguard
from ..core import db
from ..schemas.models import AskIn
from ..services import meal_service as svc

router = APIRouter()


@router.post("/api/ask")
def ask_api(payload: AskIn):
    q = (payload.question or "").strip()
    if not q:
        raise HTTPException(status_code=400, detail="先写点什么")
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")

    def finish(reply: str, kind: str, changed: bool = False, source: str = "",
               action: str = "") -> dict:
        created = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        conn.execute(
            "INSERT INTO chat_history (user_id, question, answer, kind, created_at) "
            "VALUES (?, ?, ?, ?, ?)",
            (user["id"], q, reply, kind, created),
        )
        conn.commit()
        conn.close()
        out = {"reply": reply, "kind": kind, "changed": changed, "created_at": created}
        if source:
            out["source"] = source
        if action:
            out["action"] = action
        return out

    intent = svc.ask_intent(q, user, conn)
    if intent:
        return finish(intent["reply"], "action", True, "", intent.get("action", ""))

    if payload.mode == "plan" or svc.looks_like_plan(q):
        weight = float(user.get("weight_kg") or 70)
        plan = ask_agent.parse_plan_text(q, weight)
        if not plan:
            return finish(
                "这段我没完全读懂。可以写成：周一三五训练，训练日 2500 kcal、"
                "蛋白 150g；其余休息日 2000 kcal。",
                "plan")
        plan["cycle_weeks"] = 4
        plan["start_date"] = date.today().isoformat()
        conn.execute("UPDATE users SET plan_json=? WHERE id=?",
                     (json.dumps(plan, ensure_ascii=False), user["id"]))
        conn.execute(
            "INSERT INTO presets (user_id, name, plan_json, created_at) VALUES (?, ?, ?, ?)",
            (user["id"], plan["name"], json.dumps(plan, ensure_ascii=False),
             datetime.now().strftime("%Y-%m-%d %H:%M:%S")))
        reply = ("读懂了：" + (plan["summary"] or "按这段计划设好了")
                 + " 已存成预设「" + plan["name"] + "」，今天的目标跟着变了。")
        return finish(reply, "plan", True)

    days = 30 if any(w in q for w in ("一个月", "近30", "近 30", "30天", "整月")) else 7
    ctx = svc.ask_context(conn, user, days)
    ctx["range_days"] = days
    # 带上最近几轮，「那为啥是 80 不是 70」这种追问才知道在说哪天。
    ctx["prior"] = [
        {"question": r["question"], "answer": r["answer"]}
        for r in conn.execute(
            "SELECT question, answer FROM chat_history WHERE user_id = ? "
            "ORDER BY id DESC LIMIT 3", (user["id"],)
        ).fetchall()
    ][::-1]
    try:
        ans = ask_agent.answer_question(q, ctx, user)
    except netguard.ModelUnavailable as exc:
        raise HTTPException(status_code=503, detail="智能体暂时不可用：%s" % exc)
    return finish(ans["answer"], "answer", False, ans.get("source", "rule"))


@router.get("/api/ask/history")
def ask_history_api():
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    rows = conn.execute(
        "SELECT id, question, answer, kind, created_at FROM chat_history "
        "WHERE user_id=? ORDER BY id DESC LIMIT 50",
        (user["id"],)).fetchall()
    conn.close()
    return {"items": [dict(r) for r in rows]}


@router.post("/api/ask/history/{item_id}/load")
def ask_history_load_api(item_id: int):
    """把某条历史问答重新放回当前对话。"""
    conn = db.get_conn()
    user = svc.get_user(conn)
    if not user:
        conn.close()
        raise HTTPException(status_code=401, detail="No user")
    row = conn.execute(
        "SELECT question, answer FROM chat_history WHERE id=? AND user_id=?",
        (item_id, user["id"])).fetchone()
    conn.close()
    if not row:
        raise HTTPException(status_code=404, detail="记录不存在")
    return {"question": row["question"], "answer": row["answer"]}

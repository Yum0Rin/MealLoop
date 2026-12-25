"""原有核心接口回归冒烟：路径、方法与关键响应字段不回归。"""

from __future__ import annotations

from datetime import date, timedelta


def test_health(client):
    r = client.get("/health")
    assert r.status_code == 200
    data = r.json()
    assert data["ok"] is True
    assert data["service"] == "meal-loop"
    assert data["model"]["mode"] == "fallback"
    assert "recognition" in data
    assert data["recognition"]["food"]["key_present"] is False


def test_today_returns_seed_meals_and_summary(client):
    r = client.get("/api/today")
    assert r.status_code == 200
    data = r.json()
    assert data["user"]["name"] == "Demo 用户"
    assert len(data["meals"]) == 4
    assert data["summary"]["totals"]["calories"] > 0
    assert set(data["summary"]["qer"].keys()) == {"q", "e", "r"}
    assert data["summary"]["next_move"]
    assert data["summary"]["next_move_source"] in ("rule", "model")
    assert "today_label" in data
    assert "stats" in data


def test_meal_detail_low_confidence_triggers_ask(client):
    # 种子数据第 3 餐（南瓜汤）置信度 0.58，应触发低置信追问
    r = client.get("/api/meal/3")
    assert r.status_code == 200
    data = r.json()
    assert data["show_ask"] is True
    assert data["meal"]["title"] == "南瓜汤"
    assert data["candidates"]
    assert "filling_candidates" in data

    # 第 1 餐置信度 0.93，不该追问
    r2 = client.get("/api/meal/1")
    assert r2.status_code == 200
    assert r2.json()["show_ask"] is False


def test_meal_detail_404(client):
    r = client.get("/api/meal/99999")
    assert r.status_code == 404


def test_insight_and_trend_rule_fallback(client):
    r = client.get("/api/insight")
    assert r.status_code == 200
    data = r.json()
    assert data["source"] == "rule"
    assert data["structure"]
    assert data["timing"]

    r2 = client.get("/api/trend-insight?days=7")
    assert r2.status_code == 200
    data2 = r2.json()
    assert data2["source"] == "rule"
    assert data2["summary"]


def test_metrics_and_day(client):
    r = client.get("/api/metrics?days=7")
    assert r.status_code == 200
    data = r.json()
    assert len(data["week"]) == 7
    assert len(data["month"]) >= 28
    assert data["hour_hist"] and len(data["hour_hist"]) == 24
    assert "scale_min" in data and "scale_max" in data

    today = date.today().isoformat()
    r2 = client.get(f"/api/day/{today}")
    assert r2.status_code == 200
    day = r2.json()
    assert day["date"] == today
    assert day["state"] == "recorded"
    assert len(day["meals"]) == 4

    # 过去某天（演示数据或未记录）都应返回结构
    past = (date.today() - timedelta(days=3)).isoformat()
    r3 = client.get(f"/api/day/{past}")
    assert r3.status_code == 200
    assert r3.json()["date"] == past

    # 未来日期报错
    future = (date.today() + timedelta(days=1)).isoformat()
    assert client.get(f"/api/day/{future}").status_code == 400
    assert client.get("/api/day/not-a-date").status_code == 400


def test_goals_and_onboarding_plan(client):
    r = client.get("/api/goals")
    assert r.status_code == 200
    data = r.json()
    assert data["constraint"] == "none"
    assert set(data["targets"].keys()) == {"protein", "carbs", "fats"}
    assert data["calories"] > 0

    r2 = client.get("/api/onboarding/plan?sex=female&age=22&height=165&weight=55&activity=light&goal=low_fat")
    assert r2.status_code == 200
    plan = r2.json()
    assert plan["calories"] > 0
    assert plan["bmr"] > 0 and plan["tdee"] > plan["bmr"]


def test_onboarding_save_updates_targets(client):
    payload = {
        "sex": "male", "age": 20, "height": 178, "weight": 70,
        "activity": "moderate", "goal": "low_sugar",
        "food_sources": ["食堂", "外卖"], "dining_scene": "食堂为主",
        "meal_rhythm": "regular",
    }
    r = client.post("/api/onboarding", json=payload)
    assert r.status_code == 200
    data = r.json()
    assert data["ok"] is True
    assert data["targets"]["calories"] > 0
    goals = client.get("/api/goals").json()
    assert goals["constraint"] == "low_sugar"


def test_plan_and_presets_flow(client):
    r = client.get("/api/plan")
    assert r.status_code == 200
    assert "defaults" in r.json()

    plan = {
        "mode": "training_rest",
        "week": ["train", "rest", "train", "rest", "train", "rest", "rest"],
        "days": {
            "train": {"calories": 2500, "protein": 150, "carbs": 280, "fats": 70},
            "rest": {"calories": 2000, "protein": 140, "carbs": 180, "fats": 70},
        },
    }
    r2 = client.post("/api/plan", json=plan)
    assert r2.status_code == 200
    assert r2.json()["ok"] is True

    r3 = client.post("/api/presets", json={"name": "训练日计划"})
    assert r3.status_code == 200
    presets = client.get("/api/presets").json()["presets"]
    assert len(presets) == 1
    pid = presets[0]["id"]

    assert client.post(f"/api/presets/{pid}/apply").status_code == 200
    assert client.post(f"/api/presets/{pid}/delete").status_code == 200
    assert client.get("/api/presets").json()["presets"] == []

    # 非法计划被拒
    bad = {"mode": "training_rest", "week": ["train"], "days": {}}
    assert client.post("/api/plan", json=bad).status_code == 400


def test_settings_get_and_post(client):
    r = client.get("/api/settings")
    assert r.status_code == 200
    data = r.json()
    assert data["settings"]["ask_enabled"] == 1
    assert "stats" in data

    r2 = client.post("/api/settings", json={
        "ask_enabled": False, "ask_daily_limit": 1, "gap_check_enabled": False,
    })
    assert r2.status_code == 200
    assert r2.json()["ask_enabled"] is False
    after = client.get("/api/settings").json()["settings"]
    assert after["ask_enabled"] == 0
    assert after["ask_daily_limit"] == 1
    assert after["gap_check_enabled"] == 0


def test_profile_and_training_day(client):
    r = client.post("/api/profile", json={
        "health_constraint": "muscle", "meal_rhythm": "small_meals",
    })
    assert r.status_code == 200
    assert r.json()["health_constraint"] == "muscle"

    r2 = client.post("/api/training-day", json={"training_day": True})
    assert r2.status_code == 200
    goals = client.get("/api/goals").json()
    assert goals["constraint"] == "muscle"
    assert goals["is_training_day"] is True

    assert client.post("/api/profile", json={
        "health_constraint": "bad", "meal_rhythm": "regular",
    }).status_code == 400


def test_meals_new_manual_and_feedback_confirm(client):
    r = client.post("/api/meals/new", json={
        "title": "鸡胸肉", "meal_type": "午餐", "eaten_time": "12:10",
        "source": "食堂", "calories": 300, "protein": 30, "carbs": 20, "fats": 8,
    })
    assert r.status_code == 200
    meal_id = r.json()["meal_id"]
    meal = client.get(f"/api/meal/{meal_id}").json()
    assert meal["meal"]["title"] == "鸡胸肉"
    assert meal["meal"]["source"] == "食堂"
    assert meal["show_ask"] is False

    r2 = client.post("/api/feedback", json={"meal_id": meal_id, "action": "confirm"})
    assert r2.status_code == 200
    assert r2.json()["ok"] is True
    after = client.get(f"/api/meal/{meal_id}").json()
    assert after["meal"]["status"] == "confirmed"
    assert after["feedback"]["action"] == "confirm"


def test_feedback_deny_and_undo(client):
    # 种子第 4 餐是饺子，低置信 + uncertainty=composition
    r = client.post("/api/feedback", json={
        "meal_id": 4, "action": "deny", "corrected_title": "韭菜鸡蛋/素馅饺子",
    })
    assert r.status_code == 200
    meal = client.get("/api/meal/4").json()
    assert meal["meal"]["status"] == "corrected"
    assert meal["meal"]["title"] == "韭菜鸡蛋/素馅饺子"
    assert meal["bridge"] is not None
    assert meal["can_undo"] is True

    r2 = client.post("/api/undo", json={"meal_id": 4})
    assert r2.status_code == 200
    restored = client.get("/api/meal/4").json()
    assert restored["meal"]["title"] == "饺子"
    assert restored["feedback"] is None

    # deny 不带修正标题被拒
    assert client.post("/api/feedback", json={
        "meal_id": 3, "action": "deny",
    }).status_code == 400


def test_meal_edit_calories_and_undo(client):
    r = client.post("/api/meal-edit", json={
        "meal_id": 2, "field": "calories", "value": "700",
    })
    assert r.status_code == 200
    meal = client.get("/api/meal/2").json()
    assert meal["meal"]["calories"] == 700
    assert meal["meal"]["status"] == "corrected"

    r2 = client.post("/api/undo", json={"meal_id": 2})
    assert r2.status_code == 200
    restored = client.get("/api/meal/2").json()
    assert restored["meal"]["calories"] == 650

    # 非数字被拒
    assert client.post("/api/meal-edit", json={
        "meal_id": 2, "field": "calories", "value": "abc",
    }).status_code == 400


def test_gap_dismiss_and_add(client):
    r = client.post("/api/gap", json={"action": "none"})
    assert r.status_code == 200
    assert r.json()["ok"] is True

    r2 = client.post("/api/gap", json={"action": "drink"})
    assert r2.status_code == 200
    assert "已补记" in r2.json()["message"]
    today = client.get("/api/today").json()
    assert any(m["title"] == "无糖茶/黑咖啡" for m in today["meals"])

    assert client.post("/api/gap", json={"action": "bad"}).status_code == 400


def test_export_csv_and_json(client):
    r = client.get("/api/export.csv")
    assert r.status_code == 200
    text = r.content.decode("utf-8-sig")
    assert "title,source,calories" in text
    assert "希腊酸奶配牛油果和水煮蛋" in text

    r2 = client.get("/api/export.json")
    assert r2.status_code == 200
    data = r2.json()
    assert data["profile"]["constraint"] == "none"
    assert len(data["meals"]) == 4
    assert data["feedback"] == []


def test_ask_rule_and_history(client):
    r = client.post("/api/ask", json={"question": "最近蛋白吃得够吗"})
    assert r.status_code == 200
    data = r.json()
    assert data["kind"] == "answer"
    assert data["reply"]
    assert data["source"] == "rule"

    r2 = client.post("/api/ask", json={"question": "为什么是 80 不是 70"})
    assert r2.status_code == 200
    assert "Q/E/R" in r2.json()["reply"] or "QER" in r2.json()["reply"]

    hist = client.get("/api/ask/history").json()["items"]
    assert len(hist) == 2
    load = client.post(f"/api/ask/history/{hist[0]['id']}/load")
    assert load.status_code == 200
    assert load.json()["question"]

    # 对话里直接改目标
    r3 = client.post("/api/ask", json={"question": "把目标改成控糖"})
    assert r3.status_code == 200
    assert r3.json()["action"] == "profile"
    assert client.get("/api/goals").json()["constraint"] == "low_sugar"

    assert client.post("/api/ask", json={"question": "  "}).status_code == 400


def test_stats_and_reset_demo(client):
    r = client.get("/api/stats")
    assert r.status_code == 200
    assert r.json()["auto_reports"] == 4

    # 加一条记录后重置应回到 4 条种子
    client.post("/api/meals/new", json={"title": "香蕉", "calories": 90})
    assert client.get("/api/stats").json()["auto_reports"] == 5
    r2 = client.post("/api/reset-demo")
    assert r2.status_code == 200
    assert client.get("/api/stats").json()["auto_reports"] == 4

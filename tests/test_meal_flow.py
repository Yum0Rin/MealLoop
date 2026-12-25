"""图片识别确认落库、低置信追问 / 修正 / 撤回闭环。"""

from __future__ import annotations


def _food_preview_payload(**overrides):
    payload = {
        "kind": "food",
        "title": "番茄鸡蛋面",
        "meal_type": "午餐",
        "eaten_time": "12:20",
        "items": [
            {
                "name": "番茄鸡蛋面",
                "portion": "1 碗",
                "confidence": 0.82,
                "calories": 460,
                "protein": 22,
                "carbs": 62,
                "fats": 13,
            }
        ],
        "calories": 460,
        "protein": 22,
        "carbs": 62,
        "fats": 13,
        "confidence": 0.82,
        "uncertainty": "",
        "recognition_source": "model",
        "model": "food-vlm-test",
    }
    payload.update(overrides)
    return payload


def _receipt_preview_payload(**overrides):
    payload = {
        "kind": "receipt",
        "title": "麦当劳（中关村店）",
        "meal_type": "午餐",
        "eaten_time": "12:30",
        "items": [
            {
                "name": "板烧鸡腿堡",
                "portion": "1 份",
                "qty": 1,
                "amount": 25.0,
                "confidence": 0.8,
                "calories": 480,
                "protein": 26,
                "carbs": 42,
                "fats": 22,
            },
            {
                "name": "薯条",
                "portion": "1 份",
                "qty": 1,
                "amount": 12.0,
                "confidence": 0.35,
                "calories": 300,
                "protein": 12,
                "carbs": 36,
                "fats": 10,
            },
        ],
        "calories": 780,
        "protein": 38,
        "carbs": 78,
        "fats": 32,
        "confidence": 0.8,
        "uncertainty": "",
        "recognition_source": "model",
        "model": "receipt-ocr-test",
    }
    payload.update(overrides)
    return payload


def test_from_image_receipt_confirm_creates_meal(client):
    r = client.post("/api/meals/from-image", json=_receipt_preview_payload())
    assert r.status_code == 200
    data = r.json()
    assert data["ok"] is True
    assert data["show_ask"] is False
    meal_id = data["meal_id"]

    meal = client.get(f"/api/meal/{meal_id}").json()["meal"]
    assert meal["title"] == "麦当劳（中关村店）"
    assert meal["source"] == "收据识别"
    assert meal["image_kind"] == "receipt"
    assert meal["recognition_source"] == "model"
    assert meal["confidence"] == 0.8
    assert meal["calories"] == 780
    assert [it["name"] for it in meal["items"]] == ["板烧鸡腿堡", "薯条"]
    assert meal["items"][0]["amount"] == 25.0

    today = client.get("/api/today").json()
    assert any(m["id"] == meal_id for m in today["meals"])
    assert today["summary"]["totals"]["calories"] >= 780


def test_from_image_food_confirm_creates_meal(client):
    r = client.post("/api/meals/from-image", json=_food_preview_payload())
    assert r.status_code == 200
    meal_id = r.json()["meal_id"]

    meal = client.get(f"/api/meal/{meal_id}").json()["meal"]
    assert meal["title"] == "番茄鸡蛋面"
    assert meal["meal_type"] == "午餐"
    assert meal["time"] == "12:20"
    assert meal["source"] == "照片识别"
    assert meal["image_kind"] == "food_photo"
    assert meal["recognition_source"] == "model"
    assert meal["calories"] == 460
    assert meal["items"][0]["portion"] == "1 碗"


def test_from_image_low_confidence_followup_and_undo(client):
    payload = _food_preview_payload(
        title="饺子",
        confidence=0.55,
        uncertainty="composition",
        items=[{
            "name": "饺子", "portion": "12 个", "confidence": 0.55,
            "calories": 480, "protein": 18, "carbs": 58, "fats": 17,
        }],
        calories=480, protein=18, carbs=58, fats=17,
    )
    r = client.post("/api/meals/from-image", json=payload)
    assert r.status_code == 200
    data = r.json()
    assert data["show_ask"] is True
    meal_id = data["meal_id"]

    detail = client.get(f"/api/meal/{meal_id}").json()
    assert detail["show_ask"] is True
    assert detail["ask_kind"] == "composition"

    # 用户修正菜名 → 修正记忆 + 下游 bridge
    r2 = client.post("/api/feedback", json={
        "meal_id": meal_id, "action": "deny", "corrected_title": "韭菜鸡蛋/素馅饺子",
    })
    assert r2.status_code == 200
    after = client.get(f"/api/meal/{meal_id}").json()
    assert after["meal"]["status"] == "corrected"
    assert after["meal"]["title"] == "韭菜鸡蛋/素馅饺子"
    assert after["meal"]["confidence"] == 0.95
    assert after["show_ask"] is False
    assert after["feedback"]["action"] == "deny"
    assert after["bridge"] is not None
    assert after["can_undo"] is True

    # 撤回 → 回到识别时的低置信状态，追问重新出现
    r3 = client.post("/api/undo", json={"meal_id": meal_id})
    assert r3.status_code == 200
    restored = client.get(f"/api/meal/{meal_id}").json()
    assert restored["meal"]["title"] == "饺子"
    assert restored["meal"]["confidence"] == 0.55
    assert restored["feedback"] is None
    assert restored["show_ask"] is True


def test_meals_new_accepts_image_fields(client):
    r = client.post("/api/meals/new", json={
        "title": "照片识别的沙拉",
        "meal_type": "晚餐",
        "eaten_time": "18:40",
        "source": "外卖",
        "calories": 320,
        "protein": 25,
        "carbs": 20,
        "fats": 14,
        "confidence": 0.62,
        "uncertainty": "composition",
        "items": [{"name": "鸡胸肉沙拉", "portion": "1 份", "confidence": 0.62}],
        "image_kind": "food_photo",
        "recognition_source": "model",
    })
    assert r.status_code == 200
    meal_id = r.json()["meal_id"]
    detail = client.get(f"/api/meal/{meal_id}").json()
    assert detail["meal"]["confidence"] == 0.62
    assert detail["meal"]["uncertainty"] == "composition"
    assert detail["meal"]["image_kind"] == "food_photo"
    assert detail["meal"]["recognition_source"] == "model"
    assert detail["meal"]["items"][0]["name"] == "鸡胸肉沙拉"
    assert detail["show_ask"] is True


def test_from_image_defaults_source_and_meal_type(client):
    payload = _food_preview_payload(
        meal_type="", eaten_time="08:15", calories=280, protein=12,
        carbs=30, fats=10, items=[], confidence=0.9,
    )
    r = client.post("/api/meals/from-image", json=payload)
    assert r.status_code == 200
    meal = client.get(f"/api/meal/{r.json()['meal_id']}").json()["meal"]
    assert meal["meal_type"] == "早餐"
    assert meal["source"] == "照片识别"
    assert meal["time"] == "08:15"


def test_from_image_validation_errors(client):
    assert client.post("/api/meals/from-image", json=_food_preview_payload(kind="other")).status_code == 400
    assert client.post("/api/meals/from-image", json=_food_preview_payload(title="  ")).status_code == 400
    no_nutrition = _food_preview_payload(calories=None, protein=None, carbs=None, fats=None, items=[])
    assert client.post("/api/meals/from-image", json=no_nutrition).status_code == 400


def test_from_image_derives_totals_from_items(client):
    payload = _food_preview_payload(
        calories=None, protein=None, carbs=None, fats=None,
        items=[
            {"name": "鸡胸肉", "portion": "100g", "confidence": 0.8,
             "calories": 165, "protein": 31, "carbs": 0, "fats": 3.6},
            {"name": "米饭", "portion": "150g", "confidence": 0.85,
             "calories": 174, "protein": 3.9, "carbs": 38.7, "fats": 0.5},
        ],
    )
    r = client.post("/api/meals/from-image", json=payload)
    assert r.status_code == 200
    meal = client.get(f"/api/meal/{r.json()['meal_id']}").json()["meal"]
    assert meal["calories"] == 339
    assert meal["protein"] == 34.9
    assert meal["carbs"] == 38.7
    assert meal["fats"] == 4.1

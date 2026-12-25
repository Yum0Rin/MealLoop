"""双通道图片识别测试：模型调用全部 mock，不依赖网络。"""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from app import netguard
from app.core import config
from app.services import recognition

from .conftest import JPEG_BYTES, PNG_BYTES, WEBP_BYTES

FIXTURES = Path(__file__).resolve().parent / "fixtures"


def _read_fixture(name: str) -> str:
    return (FIXTURES / name).read_text(encoding="utf-8")

RECEIPT_TEXT = """麦当劳（中关村店）
2026-12-25 12:30
板烧鸡腿堡 x1 25.00
薯条 大份 1 12.00
可乐 中杯 1 8.00
合计 45.00"""

FOOD_OBJ = {
    "title": "番茄鸡蛋面",
    "meal_type": "午餐",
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
    "note": "看起来是番茄鸡蛋面",
}


def _fake_post(calls, food_obj=None, food_raw=None):
    """模拟食物 VLM 的 JSON POST；收据通道走 multipart，不经过这里。"""
    food_obj = food_obj if food_obj is not None else FOOD_OBJ

    def _post(url, headers, body, timeout):
        calls.append({"kind": "json", "url": url, "headers": headers, "body": body, "timeout": timeout})
        content = food_raw if food_raw is not None else json.dumps(food_obj, ensure_ascii=False)
        return {"choices": [{"message": {"content": content}}]}

    return _post


def _fake_multipart(calls, receipt_text=RECEIPT_TEXT):
    """模拟收据 OCR 的 multipart POST。"""

    def _post(url, headers, fields, file_field, filename, file_bytes, file_mime, timeout):
        calls.append({
            "kind": "multipart",
            "url": url,
            "headers": headers,
            "fields": fields,
            "file_field": file_field,
            "filename": filename,
            "file_bytes": file_bytes,
            "file_mime": file_mime,
            "timeout": timeout,
        })
        return {"pages": [{"text": receipt_text}]}

    return _post


def _set_food_env(monkeypatch):
    monkeypatch.setenv("MEALLOOP_FOOD_MODEL", "food-vlm-test")
    monkeypatch.setenv("MEALLOOP_FOOD_API_KEY", "food-secret-key")
    monkeypatch.setenv("MEALLOOP_FOOD_API_URL", "https://food.example.test/v1/chat")


def _set_receipt_env(monkeypatch):
    monkeypatch.setenv("MEALLOOP_RECEIPT_MODEL", "receipt-ocr-test")
    monkeypatch.setenv("MEALLOOP_RECEIPT_API_KEY", "receipt-secret-key")
    monkeypatch.setenv("MEALLOOP_RECEIPT_API_URL", "https://receipt.example.test/v1/ocr")


# ---------------------------------------------------------------- 解析器单测

def test_parse_receipt_text_extracts_merchant_time_items_total():
    parsed = recognition.parse_receipt_text(RECEIPT_TEXT)
    assert parsed["merchant"] == "麦当劳（中关村店）"
    assert parsed["occurred_at"] == "2026-12-25 12:30"
    assert parsed["total"] == 45.0
    assert parsed["currency"] == "CNY"
    assert [it["name"] for it in parsed["items"]] == ["板烧鸡腿堡", "薯条", "可乐"]
    assert [it["qty"] for it in parsed["items"]] == [1.0, 1.0, 1.0]
    assert [it["amount"] for it in parsed["items"]] == [25.0, 12.0, 8.0]
    assert parsed["calories"] == sum(it["calories"] for it in parsed["items"])
    assert parsed["calories"] > 0
    assert parsed["meal_type"] == "午餐"
    assert 0.2 <= parsed["confidence"] <= 0.95
    assert parsed["title"] == "麦当劳（中关村店）"
    assert parsed["raw_text"] == RECEIPT_TEXT


def test_parse_receipt_text_without_items_flags_review():
    parsed = recognition.parse_receipt_text("某某便利店\n2026-12-25 08:05\n合计 0")
    assert parsed["items"] == []
    assert parsed["merchant"] == "某某便利店"
    assert parsed["confidence"] < 0.75
    assert parsed["uncertainty"] == "receipt_parse"
    assert parsed["needs_review"] is True
    assert parsed["warnings"]


def test_parse_receipt_text_real_ocr_html_table():
    """真实 DeepSeek OCR 输出：Markdown 标题 + HTML 表格。"""
    parsed = recognition.parse_receipt_text(_read_fixture("receipt_ocr_real.txt"))
    assert parsed["merchant"] == "青禾食堂"
    assert parsed["occurred_at"] == "2026-12-25 12:18"
    assert parsed["total"] == 37.0
    assert parsed["currency"] == "CNY"
    assert [it["name"] for it in parsed["items"]] == ["牛肉面", "卤蛋", "豆浆"]
    assert [it["qty"] for it in parsed["items"]] == [1.0, 1.0, 1.0]
    assert [it["amount"] for it in parsed["items"]] == [28.0, 3.0, 6.0]
    assert parsed["calories"] == sum(it["calories"] for it in parsed["items"])
    assert parsed["calories"] > 0
    assert parsed["meal_type"] == "午餐"
    assert parsed["confidence"] >= 0.75
    assert parsed["uncertainty"] == ""
    assert not any("未识别到商品行" in w for w in parsed["warnings"])
    assert not any("未识别到合计金额" in w for w in parsed["warnings"])


def test_parse_receipt_text_markdown_table_and_ocr_markers():
    text = """# 青禾食堂

**JXUFE 三食堂 · 2 号窗口**

**2026-12-25 12:18**

| 商品 | 数量 | 金额 |
| --- | --- | --- |
| <｜ref｜>牛肉面<｜/ref｜> | 1 份 | 28.00 |
| 卤蛋 | 1 个 | 3.00 |
| 豆浆 | 1 杯 | 6.00 |
| 合计 |  | 37.00 |

<｜box｜>微信支付<｜/box｜>
<｜ref｜>谢谢惠顾<｜/ref｜>"""
    parsed = recognition.parse_receipt_text(text)
    assert parsed["merchant"] == "青禾食堂"
    assert parsed["occurred_at"] == "2026-12-25 12:18"
    assert parsed["total"] == 37.0
    assert [it["name"] for it in parsed["items"]] == ["牛肉面", "卤蛋", "豆浆"]
    assert [it["amount"] for it in parsed["items"]] == [28.0, 3.0, 6.0]
    assert parsed["calories"] > 0
    assert parsed["confidence"] >= 0.75
    assert not any("未识别到商品行" in w for w in parsed["warnings"])


def test_parse_food_json_real_vlm_sample():
    """真实 ARK 食物 VLM 返回样例（doubao-seed-2-1-lite-260915）。"""
    parsed = recognition.parse_food_json(_read_fixture("food_vlm_real.txt"))
    assert parsed["title"] == "家常简餐"
    assert parsed["meal_type"] == "午餐"
    assert parsed["calories"] == 481
    assert parsed["protein"] == 20.2
    assert parsed["carbs"] == 43.8
    assert parsed["fats"] == 24.7
    assert parsed["confidence"] == 0.7
    assert "肉类" in parsed["uncertainty"]
    assert parsed["needs_review"] is True
    assert [it["name"] for it in parsed["items"]] == ["白米饭", "西兰花", "煎香肠"]
    assert [it["portion"] for it in parsed["items"]] == ["约150g", "约80g", "约100g"]


def test_default_food_model_is_seed_lite():
    assert config.food_model_config()["model"] == "doubao-seed-2-1-lite-260915"


def test_parse_food_json_extracts_dish_items_and_nutrition():
    text = "```json\n" + json.dumps(FOOD_OBJ, ensure_ascii=False) + "\n```"
    parsed = recognition.parse_food_json(text)
    assert parsed["title"] == "番茄鸡蛋面"
    assert parsed["meal_type"] == "午餐"
    assert parsed["calories"] == 460
    assert parsed["protein"] == 22.0
    assert parsed["carbs"] == 62.0
    assert parsed["fats"] == 13.0
    assert parsed["confidence"] == 0.82
    assert parsed["items"][0]["portion"] == "1 碗"
    assert parsed["items"][0]["confidence"] == 0.82


def test_parse_food_json_derives_totals_from_items():
    raw = {
        "title": "鸡胸肉沙拉",
        "items": [
            {"name": "鸡胸肉", "portion": "120g", "confidence": 0.8,
             "calories": 200, "protein": 30, "carbs": 0, "fats": 4},
            {"name": "蔬菜", "portion": "1 份", "confidence": 0.7,
             "calories": 80, "protein": 3, "carbs": 12, "fats": 2},
        ],
        "confidence": 0.78,
    }
    parsed = recognition.parse_food_json(json.dumps(raw, ensure_ascii=False))
    assert parsed["calories"] == 280
    assert parsed["protein"] == 33.0
    assert parsed["carbs"] == 12.0
    assert parsed["fats"] == 6.0
    assert len(parsed["items"]) == 2


def test_parse_food_json_rejects_non_json():
    with pytest.raises(ValueError):
        recognition.parse_food_json("这不是 JSON")


def test_validate_image_accepts_jpeg_png_webp_and_rejects_others():
    assert recognition.validate_image(JPEG_BYTES, "image/jpeg") == "image/jpeg"
    assert recognition.validate_image(PNG_BYTES, "image/png") == "image/png"
    assert recognition.validate_image(WEBP_BYTES, "image/webp") == "image/webp"
    with pytest.raises(recognition.ImageValidationError):
        recognition.validate_image(b"hello", "text/plain")
    with pytest.raises(recognition.ImageValidationError):
        recognition.validate_image(b"not a jpeg", "image/jpeg")


# ---------------------------------------------------------------- 双通道配置/调用

def test_two_channels_use_different_configs_and_request_shapes(monkeypatch):
    _set_food_env(monkeypatch)
    _set_receipt_env(monkeypatch)
    calls = []
    monkeypatch.setattr(recognition, "_http_post_json", _fake_post(calls))
    monkeypatch.setattr(recognition, "_http_post_multipart", _fake_multipart(calls))

    receipt = recognition.recognize_image("receipt", JPEG_BYTES, "image/jpeg")
    food = recognition.recognize_image("food", JPEG_BYTES, "image/jpeg")

    assert receipt["kind"] == "receipt" and receipt["source"] == "model"
    assert receipt["model"] == "receipt-ocr-test"
    assert food["kind"] == "food" and food["source"] == "model"
    assert food["model"] == "food-vlm-test"

    rc, fc = calls[0], calls[1]
    assert rc["kind"] == "multipart" and fc["kind"] == "json"
    # 不同 URL
    assert rc["url"] == "https://receipt.example.test/v1/ocr"
    assert fc["url"] == "https://food.example.test/v1/chat"
    assert rc["url"] != fc["url"]
    # 不同密钥
    assert rc["headers"]["Authorization"] == "Bearer receipt-secret-key"
    assert fc["headers"]["Authorization"] == "Bearer food-secret-key"

    # 收据：真实 DeepSeek OCR 只接受 multipart 的 purpose + file，没有 model/prompt/response_format
    assert rc["fields"] == {"purpose": "text_recognition"}
    assert "model" not in rc["fields"]
    assert "prompt" not in rc["fields"]
    assert "response_format" not in rc["fields"]
    assert rc["file_field"] == "file"
    assert rc["filename"] == "receipt.jpg"
    assert rc["file_mime"] == "image/jpeg"
    assert rc["file_bytes"] == JPEG_BYTES
    # 食物：OpenAI 兼容多模态 messages，带独立系统 prompt 与图片 data URL
    assert fc["body"]["model"] == "food-vlm-test"
    assert "messages" in fc["body"] and "prompt" not in fc["body"]
    food_prompt = fc["body"]["messages"][0]["content"]
    assert "食物照片识别" in food_prompt
    user_parts = fc["body"]["messages"][1]["content"]
    assert any(p.get("type") == "image_url" and p["image_url"]["url"].startswith("data:image/jpeg;base64,")
               for p in user_parts)
    # 响应不泄露密钥
    assert "receipt-secret-key" not in json.dumps(receipt, ensure_ascii=False)
    assert "food-secret-key" not in json.dumps(food, ensure_ascii=False)


def test_recognize_endpoint_receipt(client, monkeypatch):
    _set_receipt_env(monkeypatch)
    calls = []
    monkeypatch.setattr(recognition, "_http_post_multipart", _fake_multipart(calls))

    r = client.post(
        "/api/recognize",
        files={"file": ("receipt.jpg", JPEG_BYTES, "image/jpeg")},
        data={"kind": "receipt"},
    )
    assert r.status_code == 200
    data = r.json()
    assert data["ok"] is True
    assert data["kind"] == "receipt"
    assert data["source"] == "model"
    assert data["model"] == "receipt-ocr-test"
    assert data["merchant"] == "麦当劳（中关村店）"
    assert data["total"] == 45.0
    assert len(data["items"]) == 3
    assert data["calories"] > 0
    assert data["occurred_at"] == "2026-12-25 12:30"
    assert calls[0]["url"].endswith("/v1/ocr")
    assert calls[0]["fields"] == {"purpose": "text_recognition"}
    assert calls[0]["filename"] == "receipt.jpg"


def test_recognize_endpoint_food(client, monkeypatch):
    _set_food_env(monkeypatch)
    calls = []
    monkeypatch.setattr(recognition, "_http_post_json", _fake_post(calls))

    r = client.post(
        "/api/recognize",
        files={"file": ("lunch.png", PNG_BYTES, "image/png")},
        data={"kind": "food"},
    )
    assert r.status_code == 200
    data = r.json()
    assert data["ok"] is True
    assert data["kind"] == "food"
    assert data["source"] == "model"
    assert data["model"] == "food-vlm-test"
    assert data["title"] == "番茄鸡蛋面"
    assert data["calories"] == 460
    assert data["protein"] == 22.0
    assert data["items"][0]["portion"] == "1 碗"
    assert data["confidence"] == 0.82
    assert calls[0]["url"].endswith("/v1/chat")


def test_recognize_does_not_persist_preview(client, monkeypatch):
    _set_food_env(monkeypatch)
    monkeypatch.setattr(recognition, "_http_post_json", _fake_post([]))
    before = len(client.get("/api/today").json()["meals"])
    r = client.post(
        "/api/recognize",
        files={"file": ("lunch.jpg", JPEG_BYTES, "image/jpeg")},
        data={"kind": "food"},
    )
    assert r.status_code == 200
    assert len(client.get("/api/today").json()["meals"]) == before


# ---------------------------------------------------------------- 无 key / 严格 / 兜底

@pytest.mark.parametrize("kind,env_name", [
    ("food", "MEALLOOP_FOOD_API_KEY"),
    ("receipt", "MEALLOOP_RECEIPT_API_KEY"),
])
def test_recognize_without_key_returns_clear_503(client, kind, env_name):
    r = client.post(
        "/api/recognize",
        files={"file": ("x.jpg", JPEG_BYTES, "image/jpeg")},
        data={"kind": kind},
    )
    assert r.status_code == 503
    data = r.json()
    assert data["source"] == "error"
    assert "未配置" in data["detail"]
    assert env_name in data["detail"]


@pytest.mark.parametrize("kind", ["food", "receipt"])
def test_recognize_strict_mode_model_failure_returns_503(client, monkeypatch, kind):
    if kind == "food":
        _set_food_env(monkeypatch)
    else:
        _set_receipt_env(monkeypatch)
    monkeypatch.setattr(netguard, "STRICT_MODEL", True)

    def _boom(*args, **kwargs):
        raise RuntimeError("network down")

    monkeypatch.setattr(recognition, "_http_post_json", _boom)
    monkeypatch.setattr(recognition, "_http_post_multipart", _boom)
    r = client.post(
        "/api/recognize",
        files={"file": ("x.jpg", JPEG_BYTES, "image/jpeg")},
        data={"kind": kind},
    )
    assert r.status_code == 503
    data = r.json()
    assert data["source"] == "error"
    assert "暂时不可用" in data["detail"]


@pytest.mark.parametrize("kind", ["food", "receipt"])
def test_recognize_non_strict_fallback_marks_source_rule(client, monkeypatch, kind):
    if kind == "food":
        _set_food_env(monkeypatch)
    else:
        _set_receipt_env(monkeypatch)

    def _boom(*args, **kwargs):
        raise RuntimeError("network down")

    monkeypatch.setattr(recognition, "_http_post_json", _boom)
    monkeypatch.setattr(recognition, "_http_post_multipart", _boom)
    r = client.post(
        "/api/recognize",
        files={"file": ("x.jpg", JPEG_BYTES, "image/jpeg")},
        data={"kind": kind},
    )
    assert r.status_code == 200
    data = r.json()
    assert data["source"] == "rule"
    assert data["model"] == ""
    assert data["items"] == []
    assert data["calories"] == 0
    assert data["needs_review"] is True
    assert data["uncertainty"] == "model_fallback"
    assert data["warnings"]
    assert "回落" in data["warnings"][0]


def test_recognize_non_strict_bad_model_output_falls_back(client, monkeypatch):
    _set_food_env(monkeypatch)
    monkeypatch.setattr(
        recognition, "_http_post_json", _fake_post([], food_raw="完全不是 JSON")
    )
    r = client.post(
        "/api/recognize",
        files={"file": ("x.jpg", JPEG_BYTES, "image/jpeg")},
        data={"kind": "food"},
    )
    assert r.status_code == 200
    data = r.json()
    assert data["source"] == "rule"
    assert data["model"] == ""


# ---------------------------------------------------------------- 文件校验

def test_recognize_rejects_invalid_kind(client):
    r = client.post(
        "/api/recognize",
        files={"file": ("x.jpg", JPEG_BYTES, "image/jpeg")},
        data={"kind": "other"},
    )
    assert r.status_code == 400
    assert "receipt" in r.json()["detail"]


def test_recognize_rejects_non_image_mime(client):
    r = client.post(
        "/api/recognize",
        files={"file": ("x.txt", b"hello world", "text/plain")},
        data={"kind": "food"},
    )
    assert r.status_code == 400
    assert "JPG" in r.json()["detail"]


def test_recognize_rejects_bad_magic_bytes(client):
    r = client.post(
        "/api/recognize",
        files={"file": ("x.jpg", b"not a real jpeg file", "image/jpeg")},
        data={"kind": "food"},
    )
    assert r.status_code == 400
    assert "内容与类型" in r.json()["detail"]


def test_recognize_rejects_empty_file(client):
    r = client.post(
        "/api/recognize",
        files={"file": ("x.jpg", b"", "image/jpeg")},
        data={"kind": "food"},
    )
    assert r.status_code == 400
    assert "空的" in r.json()["detail"]


def test_recognize_rejects_oversized_file(client):
    big = b"\xff\xd8\xff" + b"\x00" * (8 * 1024 * 1024)
    r = client.post(
        "/api/recognize",
        files={"file": ("big.jpg", big, "image/jpeg")},
        data={"kind": "food"},
    )
    assert r.status_code == 400
    assert "太大" in r.json()["detail"]

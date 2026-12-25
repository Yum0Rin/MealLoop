"""pytest 公共夹具：临时 DB、干净环境、不触网。"""

from __future__ import annotations

import sys
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

JPEG_BYTES = b"\xff\xd8\xff\xe0" + b"\x00" * 128
PNG_BYTES = b"\x89PNG\r\n\x1a\n" + b"\x00" * 128
WEBP_BYTES = b"RIFF\x00\x00\x00\x00WEBP" + b"\x00" * 128


@pytest.fixture(autouse=True)
def _clean_env(monkeypatch, tmp_path):
    """每个测试都从干净环境开始：不读真实密钥、不落真实缓存、不触网。"""
    for name in (
        "ARK_API_KEY",
        "DEEPSEEK_API_KEY",
        "MEALLOOP_FOOD_API_KEY",
        "MEALLOOP_RECEIPT_API_KEY",
        "MEALLOOP_FOOD_MODEL",
        "MEALLOOP_RECEIPT_MODEL",
        "MEALLOOP_FOOD_API_URL",
        "MEALLOOP_RECEIPT_API_URL",
        "MEALLOOP_STRICT_MODEL",
        "MEALLOOP_TOKEN",
        "MEALLOOP_RATE_LIMIT",
        "MEALLOOP_AGENT_MODEL",
    ):
        monkeypatch.delenv(name, raising=False)
    from app import netguard, nutrition_agent

    monkeypatch.setattr(netguard, "STRICT_MODEL", False)
    monkeypatch.setattr(netguard, "TOKEN", "")
    monkeypatch.setattr(netguard, "RATE_LIMIT", 0)
    # 文本智能体一律走本地规则，测试不依赖外网
    monkeypatch.setattr(nutrition_agent, "_api_key", lambda: None)
    monkeypatch.setattr(nutrition_agent, "CACHE_FILE", str(tmp_path / "agent_cache.json"))
    nutrition_agent._cache.clear()
    monkeypatch.setattr(nutrition_agent, "_cache_loaded", True)
    yield


@pytest.fixture()
def client(monkeypatch, tmp_path):
    """每个测试独立临时库；lifespan 里 init_db 会重新建表并灌种子数据。"""
    from app.core import db

    monkeypatch.setattr(db, "DB_PATH", str(tmp_path / "test.db"))
    from app.main import app

    with TestClient(app) as c:
        yield c

"""环境配置：模型、密钥、路径全部从环境变量读取，不硬编码、不落仓库。

双识别通道各有一套独立配置：
- 食物照片 → 食物 VLM 模型（默认火山方舟多模态，复用 ARK_API_KEY）
- 购买收据 → 收据 OCR 模型（默认 DeepSeek OCR，复用 DEEPSEEK_API_KEY）

文本智能体（营养估算 / 问答 / 计划解析）沿用 MEALLOOP_AGENT_MODEL + ARK_API_KEY。

说明：
- 食物 VLM 默认模型为 `doubao-seed-2-1-lite-260915`（与文本智能体一致；旧的
  `doubao-1-5-vision-pro-32k-250115` 在 ARK 已下线，真实调用返回 404）。
- DeepSeek 收据 OCR 接口（`/v1/tools/ocr`）是 multipart/form-data，只接受
  `purpose` 与 `file`，没有 `model` 参数；`MEALLOOP_RECEIPT_MODEL` 仅作展示/日志标签，
  不会随请求发送。
"""

from __future__ import annotations

import os
from pathlib import Path
from typing import Dict

APP_DIR = Path(__file__).resolve().parent.parent
ROOT_DIR = APP_DIR.parent

# 单张图片上限（字节）与允许的 MIME 类型
MAX_IMAGE_BYTES = 8 * 1024 * 1024
ALLOWED_IMAGE_MIMES = ("image/jpeg", "image/png", "image/webp")


def env(name: str, default: str = "") -> str:
    return (os.environ.get(name) or "").strip() or default


def _timeout(name: str, default: float) -> float:
    raw = env(name)
    try:
        value = float(raw) if raw else default
    except ValueError:
        value = default
    return max(1.0, min(value, 120.0))


def food_model_config() -> Dict[str, object]:
    """食物照片 VLM 通道配置。"""
    return {
        "channel": "food",
        "model": env("MEALLOOP_FOOD_MODEL", "doubao-seed-2-1-lite-260915"),
        "api_key": env("MEALLOOP_FOOD_API_KEY") or env("ARK_API_KEY"),
        "url": env(
            "MEALLOOP_FOOD_API_URL",
            "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
        ),
        "timeout": _timeout("MEALLOOP_FOOD_TIMEOUT", 30.0),
        "key_env": "MEALLOOP_FOOD_API_KEY / ARK_API_KEY",
    }


def receipt_model_config() -> Dict[str, object]:
    """购买收据 OCR 通道配置。

    真实接口只接受 multipart 的 purpose + file，没有 model 参数；
    这里的 model 仅作展示标签（健康检查 / 预览里显示），不会发给接口。
    """
    return {
        "channel": "receipt",
        "model": env("MEALLOOP_RECEIPT_MODEL", "deepseek-ocr"),
        "api_key": env("MEALLOOP_RECEIPT_API_KEY") or env("DEEPSEEK_API_KEY"),
        "url": env(
            "MEALLOOP_RECEIPT_API_URL",
            "https://api.deepseek.com/v1/tools/ocr",
        ),
        "timeout": _timeout("MEALLOOP_RECEIPT_TIMEOUT", 30.0),
        "key_env": "MEALLOOP_RECEIPT_API_KEY / DEEPSEEK_API_KEY",
    }


def recognition_status() -> dict:
    """给 /health 用：只报模型名与密钥是否就位，绝不回显密钥。"""
    food = food_model_config()
    receipt = receipt_model_config()
    return {
        "food": {
            "model": food["model"],
            "url": food["url"],
            "key_present": bool(food["api_key"]),
        },
        "receipt": {
            "model": receipt["model"],
            "url": receipt["url"],
            "key_present": bool(receipt["api_key"]),
        },
    }

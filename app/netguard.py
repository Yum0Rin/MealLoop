"""公网部署的护栏：访问口令、限流、严格模式（模型不可用时不静默降级）。

MealLoop 默认跑在开发机的 127.0.0.1:8010，是「本机演示」形态：
不校验口令、不限流、模型不可用时回落本地规则，页面照常能开。

部署到公网云服务器（让所有装了这个 app 的人都能用到真智能体）时换一种形态，
靠环境变量切换：

| 环境变量 | 作用 |
| --- | --- |
| `MEALLOOP_STRICT_MODEL=1` | 模型不可用时**不回落规则**，而是显式失败（`ModelUnavailable`） |
| `MEALLOOP_TOKEN=…` | 设了之后 `/api/*` 需要请求头 `X-MealLoop-Token`；`/health` 免鉴权 |
| `MEALLOOP_RATE_LIMIT=N` | 每个 IP 每分钟最多 N 个请求（0 = 不限） |

为什么云端必须开严格模式：智能体输出一旦悄悄回落规则，页面看起来照样有「分析」，
但那不是模型给的——交付方看到的是假智能体，模型故障也被悄悄掩盖了。
本机演示形态保留兜底，是为了断网/没密钥时演示还能继续走完。

这些开关只影响**运行形态**，不改变任何业务口径；本机不开任何变量时，
行为与加这个模块之前完全一致。
"""

from __future__ import annotations

import hmac
import os
import threading
import time
from typing import Optional


def _flag(name: str) -> bool:
    return (os.environ.get(name) or "").strip().lower() in ("1", "true", "yes", "on")


STRICT_MODEL = _flag("MEALLOOP_STRICT_MODEL")
TOKEN = (os.environ.get("MEALLOOP_TOKEN") or "").strip()
RATE_LIMIT = int(((os.environ.get("MEALLOOP_RATE_LIMIT") or "0").strip()) or 0)

# 这些路径不做鉴权：探活与接口文档要能直接打开
EXEMPT_PATHS = ("/health", "/docs", "/redoc", "/openapi.json")


class ModelUnavailable(RuntimeError):
    """严格模式下模型不可用。调用方必须显式失败，不许拿规则结果冒充智能体输出。"""


class AuthError(RuntimeError):
    """访问口令不对或没带。"""


class RateLimited(RuntimeError):
    """同一 IP 请求太频繁。"""


def raise_if_strict(reason: str) -> None:
    """严格模式下抛 `ModelUnavailable`；非严格模式什么都不做（保留本机演示的老兜底）。"""
    if STRICT_MODEL:
        raise ModelUnavailable(reason)


def cache_usable(entry: Optional[dict]) -> bool:
    """缓存里的东西能不能当智能体输出返回。

    严格模式下**规则结果不能用**：缓存文件在两种形态之间是共用的，
    一旦先在兜底形态下跑过一轮，规则答案就留在缓存里；严格形态再命中缓存，
    页面会拿一条规则文本冒充智能体输出——这正是严格模式要杜绝的事。
    """
    if not isinstance(entry, dict):
        return False
    if STRICT_MODEL and str(entry.get("source") or "") == "rule":
        return False
    return True


def check_token(header_value: Optional[str]) -> None:
    """校验访问口令。没配 `MEALLOOP_TOKEN` 就等于不校验（本机演示形态）。"""
    if not TOKEN:
        return
    if not header_value or not hmac.compare_digest(header_value.strip(), TOKEN):
        raise AuthError("访问口令不对或没带")


_lock = threading.Lock()
_hits: dict = {}


def check_rate(ip: str) -> None:
    """每 IP 每分钟计数。`MEALLOOP_RATE_LIMIT=0` 表示不限。"""
    if RATE_LIMIT <= 0:
        return
    now = time.time()
    with _lock:
        bucket = [t for t in _hits.get(ip, []) if now - t < 60.0]
        if len(bucket) >= RATE_LIMIT:
            _hits[ip] = bucket
            raise RateLimited("请求太频繁，稍后再试")
        bucket.append(now)
        _hits[ip] = bucket


def model_status() -> dict:
    """给 `/health` 用：当前形态、密钥在不在、要不要口令、限流多少。"""
    key_present = bool((os.environ.get("ARK_API_KEY") or "").strip())
    return {
        "mode": "strict" if STRICT_MODEL else "fallback",
        "key_present": key_present,
        "token_required": bool(TOKEN),
        "rate_limit": RATE_LIMIT,
    }

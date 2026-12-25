"""MealLoop 后端入口：只做应用装配、护栏中间件与路由挂载。

业务逻辑在 `app/services/`，接口在 `app/routers/`，配置与数据库在 `app/core/`。
"""

from __future__ import annotations

from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.responses import JSONResponse

from . import netguard
from .core import db
from .routers import chat, meals, planning, system, today


@asynccontextmanager
async def lifespan(app: FastAPI):
    db.init_db()
    yield


app = FastAPI(title="MealLoop — 图片识别饮食记录", lifespan=lifespan)


@app.middleware("http")
async def _netguard(request, call_next):
    """公网护栏：访问口令 + 每 IP 限流。/health 等免鉴权，方便探活。"""
    try:
        if request.url.path not in netguard.EXEMPT_PATHS:
            netguard.check_token(request.headers.get("X-MealLoop-Token"))
            netguard.check_rate(request.client.host if request.client else "-")
    except netguard.AuthError as exc:
        return JSONResponse(status_code=401, content={"detail": str(exc), "source": "error"})
    except netguard.RateLimited as exc:
        return JSONResponse(status_code=429, content={"detail": str(exc), "source": "error"})
    return await call_next(request)


@app.exception_handler(netguard.ModelUnavailable)
async def _model_unavailable(request, exc):
    """模型不可用（含严格模式 / 未配置密钥）：明确报错，不给假结果。"""
    return JSONResponse(status_code=503, content={"detail": str(exc), "source": "error"})


for _router in (today.router, planning.router, meals.router, chat.router, system.router):
    app.include_router(_router)

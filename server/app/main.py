"""FastAPI 协同推理服务端应用入口：初始化视觉推理服务、注册异常处理器与路由。"""

from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.api.routes import health_routes, session_routes, vision_ws_routes
from app.core.errors import register_exception_handlers
from app.services.vision_service import VisionInferenceService


@asynccontextmanager
async def lifespan(app: FastAPI):
    # 在服务生命周期内复用同一个 MediaPipe 推理实例，避免频繁加载模型开销
    service = VisionInferenceService()
    app.state.vision_service = service
    yield
    service.close()


app = FastAPI(title="Interview System", version="0.2.0", lifespan=lifespan)
register_exception_handlers(app)

app.include_router(health_routes.router)
app.include_router(session_routes.router)
app.include_router(vision_ws_routes.router)

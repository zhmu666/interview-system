"""FastAPI application entrypoint."""

from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.api.routes import health_routes, session_routes, vision_ws_routes
from app.core.errors import register_exception_handlers
from app.services.vision_service import VisionInferenceService


@asynccontextmanager
async def lifespan(app: FastAPI):
    service = VisionInferenceService()
    app.state.vision_service = service
    yield
    service.close()


app = FastAPI(title="Interview System", version="0.2.0", lifespan=lifespan)
register_exception_handlers(app)

app.include_router(health_routes.router)
app.include_router(session_routes.router)
app.include_router(vision_ws_routes.router)

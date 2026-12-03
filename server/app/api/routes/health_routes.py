"""服务健康检查接口。"""

from fastapi import APIRouter

from app.core.errors import Envelope

router = APIRouter(tags=["Health"])


@router.get("/health", response_model=Envelope)
def health() -> Envelope:
    return Envelope(
        data={"service": "interview-system", "version": "0.2.0", "status": "running"}
    )

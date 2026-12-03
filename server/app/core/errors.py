"""统一响应信封与异常处理，兼容 v1 接口契约。"""

from datetime import datetime, timezone
from typing import Any

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field


class Envelope(BaseModel):
    """标准 API 响应结构（code / message / data / timestamp）。"""

    code: str = "OK"
    message: str = "success"
    data: Any = None
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))


def error_response(
    status_code: int,
    message: str,
    *,
    code: str,
    details: list[dict[str, Any]] | None = None,
) -> JSONResponse:
    payload = Envelope(code=code, message=message, data=details).model_dump(mode="json")
    return JSONResponse(status_code=status_code, content=payload)


async def validation_exception_handler(
    _: Request, exc: RequestValidationError
) -> JSONResponse:
    details = [
        {"loc": list(err["loc"]), "msg": err["msg"], "type": err["type"]}
        for err in exc.errors()
    ]
    return error_response(422, "请求参数无效", code="VALIDATION_ERROR", details=details)


def register_exception_handlers(app: FastAPI) -> None:
    app.add_exception_handler(
        RequestValidationError, validation_exception_handler  # type: ignore[arg-type]
    )

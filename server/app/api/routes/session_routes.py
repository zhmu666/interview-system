"""面试会话创建与模块元信息查询接口。"""

import json
from datetime import datetime, timezone
from pathlib import Path
from uuid import uuid4

from fastapi import APIRouter
from pydantic import BaseModel, Field

from app.core.errors import Envelope

router = APIRouter(prefix="/api/v1", tags=["Sessions"])
MODULES_PATH = Path(__file__).resolve().parents[4] / "contracts" / "modules.json"


class SessionRequest(BaseModel):
    title: str = Field(default="模拟面试", min_length=1, max_length=100)


class SessionDTO(BaseModel):
    session_id: str
    title: str
    created_at: datetime


class ModuleDTO(BaseModel):
    id: str
    name: str | None = None
    development_module: str | None = None
    deployment: str | None = None
    status: str = "not_implemented"
    responsibility: str
    input_contract: str
    output_contract: str


@router.post("/sessions", response_model=Envelope, status_code=201)
def create_session(body: SessionRequest) -> Envelope:
    return Envelope(
        data=SessionDTO(
            session_id=str(uuid4()),
            title=body.title,
            created_at=datetime.now(timezone.utc),
        )
    )


@router.get("/modules", response_model=Envelope)
def list_modules() -> Envelope:
    """读取 contracts/modules.json 返回系统模块划分契约。"""
    raw = json.loads(MODULES_PATH.read_text(encoding="utf8"))
    return Envelope(data=[ModuleDTO(**item) for item in raw])

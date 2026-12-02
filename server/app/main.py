import json
from pathlib import Path
from datetime import datetime, timezone
from uuid import uuid4
from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

class SessionRequest(BaseModel):
    title: str = Field(default="模拟面试", min_length=1, max_length=100)
class Session(BaseModel):
    session_id: str
    title: str
    created_at: datetime
class Module(BaseModel):
    id: str
    name: str | None = None
    development_module: str | None = None
    deployment: str | None = None
    status: str = "not_implemented"
    responsibility: str
    input_contract: str
    output_contract: str
class Envelope(BaseModel):
    code: str = "OK"
    message: str = "success"
    data: dict | list[Module] | Session | None
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))
app = FastAPI(title="Interview System", version="0.1.0")
@app.exception_handler(RequestValidationError)
async def validation_error(request: Request, exc: RequestValidationError):
    return JSONResponse(status_code=422, content=Envelope(code="VALIDATION_ERROR", message="请求参数无效", data=None).model_dump(mode="json"))
@app.get("/health", response_model=Envelope)
def health():
    return Envelope(data={"service":"interview-system", "version":"0.1.0", "status":"running"})
@app.post("/api/v1/sessions", response_model=Envelope, status_code=201)
def create_session(body: SessionRequest):
    return Envelope(data=Session(session_id=str(uuid4()), title=body.title, created_at=datetime.now(timezone.utc)))
@app.get("/api/v1/modules", response_model=Envelope)
def modules():
    return Envelope(data=[Module(**m) for m in json.loads((Path(__file__).resolve().parents[2] / "contracts" / "modules.json").read_text(encoding="utf8"))])


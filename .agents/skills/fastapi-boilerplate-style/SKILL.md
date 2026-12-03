---
name: fastapi-boilerplate-style
description: Personal Python (FastAPI + Pydantic + Pytest) backend code style profile derived from Alwil17/fastapi-boilerplate. Use this before writing or editing any Python backend code in server/, even if the task does not mention style explicitly.
---

# Python Backend Code Style Profile (fastapi-boilerplate)

Applied to FastAPI backend services using layered Clean Architecture (`routes -> services -> repositories -> db/models`), Pydantic v2 DTOs, and strict Ruff/Black/isort/Mypy hygiene.

Formatting and linting are enforced by `black` (`line-length = 88`), `isort` (`profile = "black"`), `ruff` (`E, W, F, I, C, B, UP`), and `mypy` (`check_untyped_defs = true`, `strict_optional = true`).

## 1. Layered Architecture & File Organization

Separate responsibilities strictly into `app/api/routes/`, `app/schemas/`, `app/services/`, `app/repositories/`, `app/db/models/`, and `app/core/`.

- **Routes (`*_routes.py`)**: define `APIRouter(prefix=..., tags=[...])`, validate query/body via Pydantic & `Depends(...)`, and delegate immediately to `*Service`. Never put business logic or raw DB queries in route handlers.
- **Services (`*_service.py`)**: orchestrate business rules and call `*Repository`; accept `Session` (or dependencies) in `__init__`.
- **Repositories (`*_repository.py`)**: encapsulate persistence queries and `commit`/`refresh` operations.

```python
# app/api/routes/user_routes.py
router = APIRouter(prefix="/users", tags=["Users"])
MAX_PAGE_SIZE = 100

@router.get(
    "",
    response_model=list[UserResponse],
    dependencies=[Depends(require_role(Role.ADMIN))],
)
def list_users(
    skip: int = Query(0, ge=0),
    limit: int = Query(50, ge=1, le=MAX_PAGE_SIZE),
    db: Session = Depends(get_db),
):
    """List users (admin only), ordered by id."""
    return UserService(db).list_users(skip=skip, limit=limit)
```

## 2. Pydantic v2 DTOs & Type Usage

- Use Python 3.10+ union syntax (`str | None = None`, `list[User]`), never `Optional[str]` or `List[User]`.
- Define reusable validated field types with `typing.Annotated`, `StringConstraints`, and `AfterValidator` in `app/schemas/*_dto.py`.
- Name request/response models explicitly with `DTO` / `Response` suffixes (`UserCreateDTO`, `UserUpdateDTO`, `UserResponse`).

```python
# app/schemas/user_dto.py
Email = Annotated[EmailStr, Field(max_length=100), AfterValidator(_normalize_email)]
Name = Annotated[
    str, StringConstraints(strip_whitespace=True, min_length=1, max_length=100)
]

class UserUpdateDTO(BaseModel):
    name: Name | None = None
    email: Email | None = None
```

## 3. Lifecycle & App Initialization

Use `@asynccontextmanager async def lifespan(_: FastAPI):` for startup/shutdown resource management instead of deprecated `@app.on_event("startup")` / `on_shutdown`.

```python
@asynccontextmanager
async def lifespan(_: FastAPI):
    yield
    engine.dispose()  # release pooled DB connections on graceful shutdown

app = FastAPI(lifespan=lifespan, title=settings.APP_NAME, version=settings.APP_VERSION)
```

## 4. Error Handling Philosophy

- Centralize all non-2xx HTTP responses through a single envelope helper (`error_response(status_code, message, *, code=..., details=..., headers=...)`) registered on `app` via `register_exception_handlers(app)`.
- Preserve security headers and `request_id` correlation on every error response.
- Never leak raw exception internals or rejected user input (e.g., passwords in 422 validation errors) back into responses or logs.

```python
def error_response(
    status_code: int,
    message: str,
    *,
    code: str | None = None,
    details: list | None = None,
    headers: Mapping[str, str] | None = None,
) -> JSONResponse:
    error: dict = {
        "code": code or ERROR_CODES.get(status_code, f"http_{status_code}"),
        "message": message,
        "request_id": request_id_var.get(),
    }
    if details is not None:
        error["details"] = details
    return JSONResponse({"error": error}, status_code=status_code, headers=headers)
```

- In Services, return `None` / `False` for not-found/auth-mismatch lookups, and raise explicit `ValueError` for domain invariant violations.

## 5. Comments & Docstrings

- Keep comments sparse and high-signal: explain *why* a security or lifecycle choice is made (e.g., constant-time check, middleware ordering, stripping `input` from validation errors).
- Use concise triple-quoted docstrings on public helpers, route endpoints, and modules that define cross-cutting contracts.

## 6. Testing Style

- Use flat `pytest` functions (`test_<behavior>`) with `TestClient` fixtures and `@pytest.mark.parametrize` for boundary/malformed inputs.
- Assert full observable behavior per test: status code, JSON envelope fields, security/correlation headers, and `caplog` records when verifying logging.

```python
@pytest.mark.parametrize("bad", ["a b", "x" * 65, "id;drop"])
def test_malformed_inbound_request_id_is_replaced(client, bad):
    response = client.get("/health/live", headers={"X-Request-ID": bad})
    assert REQUEST_ID.fullmatch(response.headers["X-Request-ID"])
```

## 7. What NOT to Default To

- **Do not** put all routes, schemas, and logic into a single `main.py` file once beyond trivial health checks — split into `routes/`, `schemas/`, `services/`, `core/`.
- **Do not** use `on_event("startup")` or `on_event("shutdown")`; always use `lifespan`.
- **Do not** use `typing.Optional` / `typing.List` / `typing.Dict`; use PEP 585/604 `X | None`, `list[X]`, `dict[K, V]`.
- **Do not** echo raw `exc.errors()` (which include `input` values) in 422 handlers.

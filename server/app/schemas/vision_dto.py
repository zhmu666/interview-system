"""Pydantic v2 DTOs for Part B partitioned vision inference."""

from enum import Enum

from pydantic import BaseModel, Field


class PartitionMode(str, Enum):
    LOCAL_ALL = "LOCAL_ALL"
    REMOTE_ALL = "REMOTE_ALL"
    SPLIT_AFTER_M2 = "SPLIT_AFTER_M2"
    SPLIT_AFTER_M3 = "SPLIT_AFTER_M3"


class PoseDTO(BaseModel):
    yaw: float
    pitch: float
    roll: float


class ActionScoreDTO(BaseModel):
    name: str
    score: float


class LandmarkDTO(BaseModel):
    x: float
    y: float
    z: float


class FeaturePayloadDTO(BaseModel):
    """Lightweight M3 output uploaded in SPLIT_AFTER_M3 mode."""

    landmarks: list[list[float]] = Field(default_factory=list)
    blendshapes: list[ActionScoreDTO] = Field(default_factory=list)
    matrix: list[float] | None = None


class VisionInferenceResponse(BaseModel):
    frame_id: int
    mode: PartitionMode
    network_profile: str
    face_detected: bool
    landmarks: list[list[float]] = Field(default_factory=list)
    actions: list[ActionScoreDTO] = Field(default_factory=list)
    pose: PoseDTO | None = None
    m2_ms: float = 0.0
    m3_ms: float = 0.0
    m4_ms: float = 0.0
    m5_ms: float = 0.0
    server_total_ms: float = 0.0
    simulated_network_ms: float = 0.0
    upload_bytes: int = 0
    download_bytes: int = 0

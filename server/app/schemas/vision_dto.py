"""Part B/C 计算切分视觉推理的 Pydantic v2 数据传输对象（DTO）。"""

from enum import Enum

from pydantic import BaseModel, Field, FiniteFloat


class PartitionMode(str, Enum):
    """计算切分模式：全本地、全远程、图像预处理后切分（M2）、关键点后切分（M3）。"""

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
    score: FiniteFloat


class FeaturePayloadDTO(BaseModel):
    """SPLIT_AFTER_M3 模式下端侧上传的特征载荷（模型输出的关键点 + 表情系数 + 变换矩阵）。"""

    landmarks: list[tuple[FiniteFloat, FiniteFloat, FiniteFloat]] = Field(default_factory=list)
    blendshapes: list[ActionScoreDTO] = Field(default_factory=list)
    matrix: list[FiniteFloat] | None = Field(default=None, min_length=16, max_length=16)


class VisionInferenceResponse(BaseModel):
    """服务端视觉协同推理统一返回结果，附带各算子耗时与仿真网络指标。"""

    frame_id: int
    mode: PartitionMode
    network_profile: str
    face_detected: bool
    landmarks: list[tuple[FiniteFloat, FiniteFloat, FiniteFloat]] = Field(default_factory=list)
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

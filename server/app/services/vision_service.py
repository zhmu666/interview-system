"""MediaPipe Python isomorphic vision inference service (M2-M5)."""

import io
import math
import time
from pathlib import Path

import mediapipe as mp
import numpy as np
from PIL import Image

from app.schemas.vision_dto import (
    ActionScoreDTO,
    FeaturePayloadDTO,
    PartitionMode,
    PoseDTO,
    VisionInferenceResponse,
)

DEFAULT_MODEL_PATH = (
    Path(__file__).resolve().parents[3]
    / "android"
    / "app"
    / "src"
    / "main"
    / "assets"
    / "face_landmarker.task"
)


def estimate_head_pose_matrix3x3(rot: np.ndarray) -> PoseDTO | None:
    """Decompose 3x3 rotation matrix R = Rz(roll) * Ry(yaw) * Rx(pitch) to degrees."""
    if rot.shape != (3, 3) or not np.all(np.isfinite(rot)):
        return None
    norm_cols = np.linalg.norm(rot, axis=0)
    if np.any(norm_cols < 1e-6):
        return None
    r = rot / norm_cols

    yaw = math.asin(max(-1.0, min(1.0, float(-r[2, 0]))))
    if abs(math.cos(yaw)) > 1e-6:
        pitch = math.atan2(float(r[2, 1]), float(r[2, 2]))
        roll = math.atan2(float(r[1, 0]), float(r[0, 0]))
    else:
        pitch = math.atan2(float(-r[1, 2]), float(r[1, 1]))
        roll = 0.0
    return PoseDTO(
        yaw=math.degrees(yaw),
        pitch=math.degrees(pitch),
        roll=math.degrees(roll),
    )


def estimate_head_pose_flat16(flat: list[float] | None) -> PoseDTO | None:
    """Convert column-major 16-float matrix from Android MediaPipe to 3x3 and decompose."""
    if not flat or len(flat) != 16:
        return None
    arr = np.array(flat, dtype=np.float64).reshape((4, 4), order="F")
    return estimate_head_pose_matrix3x3(arr[:3, :3])


def top_blendshapes(scores: list[ActionScoreDTO]) -> list[ActionScoreDTO]:
    valid = [s for s in scores if math.isfinite(s.score)]
    valid.sort(key=lambda s: s.score, reverse=True)
    return valid[:5]


class VisionInferenceService:
    """Wraps MediaPipe FaceLandmarker and independent M2-M5 operators."""

    def __init__(self, model_path: Path = DEFAULT_MODEL_PATH) -> None:
        self.model_path = model_path
        self._landmarker: mp.tasks.vision.FaceLandmarker | None = None

    def initialize(self) -> None:
        if self._landmarker is not None:
            return
        if not self.model_path.exists():
            raise FileNotFoundError(f"Face model not found: {self.model_path}")
        options = mp.tasks.vision.FaceLandmarkerOptions(
            base_options=mp.tasks.BaseOptions(model_asset_path=str(self.model_path)),
            running_mode=mp.tasks.vision.RunningMode.IMAGE,
            num_faces=1,
            output_face_blendshapes=True,
            output_facial_transformation_matrixes=True,
        )
        self._landmarker = mp.tasks.vision.FaceLandmarker.create_from_options(options)

    def close(self) -> None:
        if self._landmarker is not None:
            self._landmarker.close()
            self._landmarker = None

    def process_image_bytes(
        self,
        jpeg_bytes: bytes,
        *,
        frame_id: int,
        mode: PartitionMode,
        network_profile: str,
        rotation_deg: int,
        upload_bytes: int,
    ) -> VisionInferenceResponse:
        if self._landmarker is None:
            self.initialize()
        assert self._landmarker is not None

        t0 = time.perf_counter()
        img = Image.open(io.BytesIO(jpeg_bytes)).convert("RGB")
        if mode == PartitionMode.REMOTE_ALL and rotation_deg != 0:
            # PIL rotate uses counter-clockwise positive; Android rotationDegrees is clockwise.
            img = img.rotate(-rotation_deg, expand=True)
        rgb = np.asarray(img, dtype=np.uint8)
        t_m2 = time.perf_counter()

        mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
        result = self._landmarker.detect(mp_image)
        t_m3 = time.perf_counter()

        landmarks: list[list[float]] = []
        if result.face_landmarks:
            landmarks = [
                [round(float(lm.x), 5), round(float(lm.y), 5), round(float(lm.z), 5)]
                for lm in result.face_landmarks[0]
            ]

        raw_scores: list[ActionScoreDTO] = []
        if result.face_blendshapes:
            raw_scores = [
                ActionScoreDTO(name=c.category_name, score=float(c.score))
                for c in result.face_blendshapes[0]
            ]
        actions = top_blendshapes(raw_scores)
        t_m4 = time.perf_counter()

        pose: PoseDTO | None = None
        if result.facial_transformation_matrixes:
            mat = np.asarray(result.facial_transformation_matrixes[0], dtype=np.float64)
            pose = estimate_head_pose_matrix3x3(mat[:3, :3])
        t_m5 = time.perf_counter()

        return VisionInferenceResponse(
            frame_id=frame_id,
            mode=mode,
            network_profile=network_profile,
            face_detected=len(landmarks) > 0,
            landmarks=landmarks,
            actions=actions,
            pose=pose,
            m2_ms=(t_m2 - t0) * 1000.0,
            m3_ms=(t_m3 - t_m2) * 1000.0,
            m4_ms=(t_m4 - t_m3) * 1000.0,
            m5_ms=(t_m5 - t_m4) * 1000.0,
            server_total_ms=(t_m5 - t0) * 1000.0,
            upload_bytes=upload_bytes,
        )

    def process_features(
        self,
        payload: FeaturePayloadDTO,
        *,
        frame_id: int,
        network_profile: str,
        upload_bytes: int,
    ) -> VisionInferenceResponse:
        t0 = time.perf_counter()
        actions = top_blendshapes(payload.blendshapes)
        t_m4 = time.perf_counter()
        pose = estimate_head_pose_flat16(payload.matrix)
        t_m5 = time.perf_counter()

        return VisionInferenceResponse(
            frame_id=frame_id,
            mode=PartitionMode.SPLIT_AFTER_M3,
            network_profile=network_profile,
            face_detected=len(payload.landmarks) > 0,
            landmarks=payload.landmarks,
            actions=actions,
            pose=pose,
            m4_ms=(t_m4 - t0) * 1000.0,
            m5_ms=(t_m5 - t_m4) * 1000.0,
            server_total_ms=(t_m5 - t0) * 1000.0,
            upload_bytes=upload_bytes,
        )

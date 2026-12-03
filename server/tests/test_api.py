import io
import json
import math
import struct

from fastapi.testclient import TestClient
from PIL import Image

from app.main import app
from app.services.vision_service import estimate_head_pose_flat16

client = TestClient(app)


def _rotation_matrix_flat16(yaw: float, pitch: float, roll: float) -> list[float]:
    a = math.radians(yaw)
    b = math.radians(pitch)
    c = math.radians(roll)
    cy, sy = math.cos(a), math.sin(a)
    cp, sp = math.cos(b), math.sin(b)
    cr, sr = math.cos(c), math.sin(c)
    return [
        cr * cy,
        sr * cy,
        -sy,
        0.0,
        cr * sy * sp - sr * cp,
        sr * sy * sp + cr * cp,
        cy * sp,
        0.0,
        cr * sy * cp + sr * sp,
        sr * sy * cp - cr * sp,
        cy * cp,
        0.0,
        0.0,
        0.0,
        0.0,
        1.0,
    ]


def test_health():
    assert client.get("/health").json()["data"]["status"] == "running"


def test_sessions():
    a = client.post("/api/v1/sessions", json={})
    b = client.post("/api/v1/sessions", json={})
    assert a.status_code == 201
    assert a.json()["data"]["session_id"] != b.json()["data"]["session_id"]


def test_modules():
    assert [m["id"] for m in client.get("/api/v1/modules").json()["data"]] == [
        f"M{i}" for i in range(1, 11)
    ]


def test_validation():
    assert (
        client.post("/api/v1/sessions", json={"title": ""}).json()["code"]
        == "VALIDATION_ERROR"
    )


def test_pose_flat16_matches_android_convention():
    pose = estimate_head_pose_flat16(_rotation_matrix_flat16(25.0, -12.0, 8.0))
    assert pose is not None
    assert math.isclose(pose.yaw, 25.0, abs_tol=1e-3)
    assert math.isclose(pose.pitch, -12.0, abs_tol=1e-3)
    assert math.isclose(pose.roll, 8.0, abs_tol=1e-3)


def test_ws_vision_config_and_split_after_m3():
    with TestClient(app) as ws_client:
        with ws_client.websocket_connect("/ws/v1/vision") as ws:
            ws.send_text(json.dumps({"type": "config", "network_profile": "WIFI_20M"}))
            ack = json.loads(ws.receive_text())
            assert ack == {"type": "config_ack", "network_profile": "WIFI_20M"}

            header = struct.pack("!BBHIq", 1, 3, 0, 7, 123456)
            payload = json.dumps(
                {
                    "landmarks": [[0.5, 0.5, 0.0]],
                    "blendshapes": [
                        {"name": "eyeBlinkLeft", "score": 0.42},
                        {"name": "jawOpen", "score": 0.15},
                    ],
                    "matrix": _rotation_matrix_flat16(10.0, -5.0, 2.0),
                }
            ).encode("utf-8")
            ws.send_bytes(header + payload)

            resp = json.loads(ws.receive_text())
            assert resp["frame_id"] == 7
            assert resp["mode"] == "SPLIT_AFTER_M3"
            assert resp["network_profile"] == "WIFI_20M"
            assert resp["face_detected"] is True
            assert resp["actions"][0]["name"] == "eyeBlinkLeft"
            assert math.isclose(resp["pose"]["yaw"], 10.0, abs_tol=1e-2)
            assert resp["upload_bytes"] == len(header + payload)
            assert resp["download_bytes"] > 0


def test_ws_vision_remote_image_blank_frame():
    buf = io.BytesIO()
    Image.new("RGB", (160, 120), color=(20, 20, 20)).save(buf, format="JPEG")
    jpeg = buf.getvalue()

    with TestClient(app) as ws_client:
        with ws_client.websocket_connect("/ws/v1/vision") as ws:
            header = struct.pack("!BBHIq", 1, 2, 0, 1, 999)
            ws.send_bytes(header + jpeg)
            resp = json.loads(ws.receive_text())
            assert resp["frame_id"] == 1
            assert resp["mode"] == "SPLIT_AFTER_M2"
            assert resp["face_detected"] is False
            assert resp["m3_ms"] >= 0.0


def test_ws_vision_ping_pong():
    with TestClient(app) as ws_client:
        with ws_client.websocket_connect("/ws/v1/vision") as ws:
            ws.send_text(json.dumps({"type": "ping", "client_ts_ns": 42}))
            pong = json.loads(ws.receive_text())
            assert pong["type"] == "pong"
            assert pong["client_ts_ns"] == 42

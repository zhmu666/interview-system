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

            reply = ws.receive_text()
            resp = json.loads(reply)
            assert resp["frame_id"] == 7
            assert resp["mode"] == "SPLIT_AFTER_M3"
            assert resp["network_profile"] == "WIFI_20M"
            assert resp["face_detected"] is True
            assert resp["actions"][0]["name"] == "eyeBlinkLeft"
            assert math.isclose(resp["pose"]["yaw"], 10.0, abs_tol=1e-2)
            assert resp["upload_bytes"] == len(header + payload)
            assert resp["download_bytes"] > 0
            assert len(reply.encode("utf-8")) == resp["download_bytes"]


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

def test_module_status_and_deployment():
    modules = {m["id"]: m for m in client.get("/api/v1/modules").json()["data"]}
    assert modules["M8"]["status"] == "requires_external_model"
    assert modules["M4"]["status"] == "implemented"
    assert modules["M9"]["deployment"] == "local"


def test_ws_rejects_bad_requests_and_recovers():
    with TestClient(app) as api, api.websocket_connect("/ws/v1/vision") as ws:
        for text in ["{", "[]", '{"type":"config","network_profile":"unknown"}']:
            ws.send_text(text)
            assert "error" in ws.receive_json()
        for version, mode, rot, payload in [(2, 1, 0, b""), (1, 1, 45, b""),
                (1, 3, 0, b'{"landmarks":[[1]]}'), (1, 2, 0, b"invalid")]:
            ws.send_bytes(struct.pack("!BBHIq", version, mode, rot, 42, 0) + payload)
            err = ws.receive_json()
            assert "error" in err and err["frame_id"] == 42
        ws.send_json({"type": "ping", "client_ts_ns": 93})
        assert ws.receive_json()["client_ts_ns"] == 93


def test_ws_remote_all_size_and_network_delay():
    from app.api.routes.vision_ws_routes import encode_reply
    from app.core.network_sim import NetworkProfile, NetworkSimulator
    from app.schemas.vision_dto import VisionInferenceResponse

    # Vary JSON length, UTF-8 content and timing precision, including 3 to 4 digits.
    for profile in NetworkProfile:
        simulator = NetworkSimulator(profile)
        for n in range(850):
            sample = VisionInferenceResponse(
                frame_id=n, mode="SPLIT_AFTER_M3", network_profile=profile.value,
                face_detected=True, upload_bytes=320 + n,
                actions=[{"name": "动作" + "x" * n, "score": 0.5}],
            )
            raw = encode_reply(sample, simulator, simulator.delay_ms(sample.upload_bytes))
            parsed = json.loads(raw)
            actual = len(raw.encode("utf-8"))
            assert parsed["download_bytes"] == actual
            expected = simulator.delay_ms(320 + n) + simulator.delay_ms(actual)
            assert math.isclose(parsed["simulated_network_ms"], expected, abs_tol=1e-6)

    buf = io.BytesIO()
    Image.new("RGB", (120, 80)).save(buf, format="JPEG")
    with TestClient(app) as api, api.websocket_connect("/ws/v1/vision") as ws:
        ws.send_json({"type": "config", "network_profile": "WIFI_20M"})
        assert ws.receive_json()["type"] == "config_ack"
        packet = struct.pack("!BBHIq", 1, 1, 90, 27, 0) + buf.getvalue()
        ws.send_bytes(packet)
        body = ws.receive_text()
        result = json.loads(body)
        assert result["mode"] == "REMOTE_ALL" and result["frame_id"] == 27
        size = len(body.encode("utf8"))
        assert size == result["download_bytes"]
        assert math.isclose(result["simulated_network_ms"], 10 + (len(packet) + size) * 8 / 20000)


def test_unknown_command_and_mode_return_errors_on_same_socket():
    with TestClient(app) as api, api.websocket_connect("/ws/v1/vision") as ws:
        ws.send_json({"type": "invalid"})
        assert "error" in ws.receive_json()
        ws.send_bytes(struct.pack("!BBHIq", 1, 99, 0, 365, 1))
        response = ws.receive_json()
        assert response["frame_id"] == 365 and "error" in response
        ws.send_json({"type": "ping", "client_ts_ns": 7})
        assert ws.receive_json()["client_ts_ns"] == 7

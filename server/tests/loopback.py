"""Live Uvicorn loopback test. Run from server/ with python tests/loopback.py."""
import io
import json
import socket
import struct
import subprocess
import sys
import time
import httpx
from PIL import Image
from websockets.sync.client import connect


def main():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    proc = subprocess.Popen([sys.executable, "-m", "uvicorn", "app.main:app",
                             "--host", "127.0.0.1", "--port", str(port), "--log-level", "error"])
    try:
        with httpx.Client(base_url=f"http://127.0.0.1:{port}", trust_env=False) as client:
            for _ in range(100):
                try:
                    assert client.get("/health").json()["code"] == "OK"
                    break
                except httpx.ConnectError:
                    if proc.poll() is not None:
                        raise RuntimeError("Uvicorn exited")
                    time.sleep(.15)
            else:
                raise TimeoutError("Server startup")
            assert len(client.get("/api/v1/modules").json()["data"]) == 10
            assert client.post("/api/v1/sessions", json={}).status_code == 201
            print("HTTP health / modules / sessions OK")
        with connect(f"ws://127.0.0.1:{port}/ws/v1/vision",proxy=None) as ws:
            buf = io.BytesIO()
            Image.new("RGB",(640,480),(25,25,25)).save(buf, format="JPEG")
            for i, profile in enumerate(("UNLIMITED","WIFI_20M","4G_5M","WEAK_1M")):
                ws.send(json.dumps(dict(type="config",network_profile=profile)))
                assert json.loads(ws.recv(timeout=5))["network_profile"] == profile
                ws.send(json.dumps(dict(type="ping",client_ts_ns=123)))
                assert json.loads(ws.recv(timeout=5))["client_ts_ns"] == 123
                for mode in (1,2,3):
                    fid = i*3 + mode
                    data = buf.getvalue() if mode != 3 else b'{"landmarks":[],"blendshapes":[]}'
                    msg = struct.pack("!BBHIq",1,mode,90 if mode == 1 else 0,fid,0) + data
                    ws.send(msg)
                    text = ws.recv(timeout=15)
                    r = json.loads(text)
                    assert r["network_profile"] == profile and r["frame_id"] == fid
                    assert not r["face_detected"] and r["upload_bytes"] == len(msg)
                    assert len(text.encode("utf8")) == r["download_bytes"]
                    print(profile, r["mode"], "blank input OK", fid)
    finally:
        proc.terminate()
        proc.wait(timeout=10)


if __name__ == "__main__":
    main()

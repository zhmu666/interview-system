"""Part B/C 视觉计算切分 WebSocket 网关：处理控制指令、Ping 探针与二进制推理帧。"""

import asyncio
import json
import struct

from fastapi import APIRouter, WebSocket, WebSocketDisconnect

from app.core.network_sim import NetworkProfile, NetworkSimulator
from app.schemas.vision_dto import FeaturePayloadDTO, PartitionMode

router = APIRouter(tags=["VisionPartition"])

# 二进制帧头（16 字节大端序）：version(1B), mode_code(1B), rotation_deg(2B), frame_id(4B), client_ts_ns(8B)
HEADER_STRUCT = struct.Struct("!BBHIq")
MODE_BY_CODE = {
    1: PartitionMode.REMOTE_ALL,
    2: PartitionMode.SPLIT_AFTER_M2,
    3: PartitionMode.SPLIT_AFTER_M3,
}


@router.websocket("/ws/v1/vision")
async def vision_partition_ws(websocket: WebSocket) -> None:
    await websocket.accept()
    simulator = NetworkSimulator(NetworkProfile.UNLIMITED)
    vision_service = websocket.app.state.vision_service

    try:
        while True:
            message = await websocket.receive()
            if message["type"] == "websocket.disconnect":
                break

            # 1. 处理文本控制信令：网络档位配置与 Part C 轻量 Ping/Pong RTT 探测
            if "text" in message and message["text"] is not None:
                data = json.loads(message["text"])
                msg_type = data.get("type")
                if msg_type == "config":
                    profile = NetworkProfile(data.get("network_profile", "UNLIMITED"))
                    simulator.set_profile(profile)
                    await websocket.send_text(
                        json.dumps(
                            {"type": "config_ack", "network_profile": profile.value}
                        )
                    )
                elif msg_type == "ping":
                    await simulator.apply_uplink_delay(16)
                    await simulator.apply_downlink_delay(32)
                    await websocket.send_text(
                        json.dumps(
                            {
                                "type": "pong",
                                "client_ts_ns": data.get("client_ts_ns", 0),
                                "network_profile": simulator.profile.value,
                            }
                        )
                    )
                continue

            # 2. 解析二进制推理帧头，并注入上行仿真延迟
            raw_bytes = message.get("bytes")
            if not raw_bytes or len(raw_bytes) < HEADER_STRUCT.size:
                continue

            _, mode_code, rotation_deg, frame_id, _ = HEADER_STRUCT.unpack_from(raw_bytes)
            mode = MODE_BY_CODE.get(mode_code)
            if mode is None:
                await websocket.send_text(
                    json.dumps({"error": f"Unknown mode code: {mode_code}"})
                )
                continue

            payload = raw_bytes[HEADER_STRUCT.size :]
            upload_bytes = len(raw_bytes)
            up_delay_ms = await simulator.apply_uplink_delay(upload_bytes)

            # 3. 按切分模式分发推理任务，最后注入下行仿真延迟并回传结果
            if mode == PartitionMode.SPLIT_AFTER_M3:
                dto = FeaturePayloadDTO.model_validate_json(payload.decode("utf-8"))
                response = await asyncio.to_thread(
                    vision_service.process_features,
                    dto,
                    frame_id=frame_id,
                    network_profile=simulator.profile.value,
                    upload_bytes=upload_bytes,
                )
            else:
                response = await asyncio.to_thread(
                    vision_service.process_image_bytes,
                    payload,
                    frame_id=frame_id,
                    mode=mode,
                    network_profile=simulator.profile.value,
                    rotation_deg=rotation_deg,
                    upload_bytes=upload_bytes,
                )

            down_bytes = len(response.model_dump_json().encode("utf-8"))
            down_delay_ms = await simulator.apply_downlink_delay(down_bytes)
            response.download_bytes = down_bytes
            response.simulated_network_ms = up_delay_ms + down_delay_ms
            await websocket.send_text(response.model_dump_json())
    except WebSocketDisconnect:
        return

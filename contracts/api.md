# 模拟面试系统接口 v1

HTTP 响应包含 code、message、data、timestamp。成功码 OK，参数错误返回 HTTP 422。

| 接口 | 请求与响应 |
|---|---|
| GET /health | 服务名、版本与运行状态。模型在首次图像推理时加载。 |
| POST /api/v1/sessions | 请求体 {} 或带 title 的对象（1 至 100 字符），返回 201、UUID、标题及 UTC 时间，无数据库持久化。 |
| GET /api/v1/modules | 读取 modules.json。implemented 表示有实现，requires_external_model 表示依赖用户另行提供模型。 |

## WebSocket /ws/v1/vision

发送文本 {"type":"config","network_profile":"WIFI_20M"}，返回 config_ack。可选 UNLIMITED、WIFI_20M、4G_5M、WEAK_1M。文本 {"type":"ping","client_ts_ns":42} 返回 pong、原时间戳和档位。仿真器对探针采用上行 16 B、下行 32 B 的固定估计。

推理请求头按大端序 !BBHIq 排列。依次为协议版本 1（1 B）、模式（1 B）、顺时针旋转角 0/90/180/270（2 B）、帧号（4 B）、端侧时间戳 ns（8 B）。

| 模式码 | 载荷 |
|---|---|
| 1 | 原方向整帧 JPEG，质量参数 95 |
| 2 | 端侧已旋转的整帧 JPEG，质量参数 70，旋转字段为 0 |
| 3 | UTF-8 JSON，landmarks 为三元坐标数组，blendshapes 为 name / score 列表，matrix 可选，按列存储 16 个数 |

响应 JSON 通过 frame_id 匹配。返回 landmarks、actions、pose、face_detected、各阶段毫秒数、仿真毫秒数与应用层收发字节数。未检出时点集为空。错误返回 error，帧号可用时附 frame_id。调试使用受信局域网或 USB，整帧及关键点均可能包含个人信息。

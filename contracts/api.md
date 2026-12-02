# 第一阶段接口契约
所有响应：code、message、data、timestamp（UTC ISO8601）。成功 code=OK；参数错误 HTTP422 / VALIDATION_ERROR；网络错误由客户端展示，不生成伪响应。
GET /health：data 包含 service、version、status。
POST /api/v1/sessions：JSON {"title":"模拟面试"}，title 可省略，长度1—100；HTTP201，返回 session_id(UUID)、title、created_at。无数据库、不保存会话，不提供查询接口。
GET /api/v1/modules：返回下列十节点。部署属性是未来执行约束，非当前算法已实现声明。全部业务算法 not_implemented。

- M1 视频采集 / 音视频采集 / fixed_local：采集视频帧、时间戳和帧序号
- M2 图像预处理 / 视觉分析 / local_or_remote：方向、尺寸及格式预处理
- M3 人脸检测与特征预处理 / 视觉分析 / local_or_remote：向M4提供人脸区域或特征，向M5提供关键点及参数
- M4 面部表情识别 / 视觉分析 / local_or_remote：输出Blendshapes等可观察动作特征，不推断真实情绪
- M5 头部姿态估计 / 视觉分析 / local_or_remote：输出Yaw、Pitch、Roll
- M6 音频采集 / 音视频采集 / fixed_local：采集PCM和时间戳
- M7 音频预处理 / 音频分析 / local_or_remote：格式整理及重采样
- M8 语音识别 / 音频分析 / local_or_remote：输出带时间信息的文本
- M9 多模态对齐与汇总 / 多模态汇总 / local_or_remote：按视频帧和音频片段时间戳对齐M4、M5、M8
- M10 训练反馈与展示 / 反馈展示 / fixed_local：生成训练反馈并在Android展示

后续输入输出必须携带 session_id、视频 frame_id/时间戳或音频片段起止时间。M3→M4 人脸区域或约定特征，M3→M5 关键点及必要参数；具体二进制载荷、单位、坐标及版本在算法阶段细化。当前不提供分析API。

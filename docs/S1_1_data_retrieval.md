# S1第1轮数据取回核验
原始run_id：S1_1_76d2280e-fb4a-41be-ae94-b4566905b286。
手机：10AEAA33PT000PG，vivo V2415A，Android16。
实际目录：/sdcard/Android/data/edu.interview/files/Documents/S1_1_76d2280e-fb4a-41be-ae94-b4566905b286/（应用专属外部存储，不是电脑目录；常见物理别名/storage/emulated/0）。
CSV81324字节，JSON774字节，已原样adb pull至experiments/results/raw/同名目录；两文件SHA256与手机端一致。没有修改手机或电脑原始记录，没有重新实验。
CSV474帧、0失败、474有人脸，时间戳严格递增，计时字段无空值或非有限值；首帧间隔为空属正常。实际图像尺寸1080×1088，与元数据requested_resolution=640x480不同，requested只是请求值，后续应以真实CSV尺寸控制条件，勿误报为640×480。
JSON complete=true，run_id/场景/轮次、模型、版本、设备、起止时间、电量字段齐全；brightness_and_environment和thermal_notes仍unknown，缺电量模式、精确APK构建hash，不视为完整实验环境记录。
UTC起止08:35:42.212947至08:36:47.290672（北京时间16:35:42至16:36:47），总65.077725秒。正式记录首末结果跨度59.719243465秒，符合5秒预热+60秒正式测量的预期；首末帧跨度小于60秒是正常采样边界。
源码record仅在receive>=start+5秒且end<start+65秒写帧，预热按逻辑排除。不过JSON未保存start的单调时钟值，不能只用已存CSV独立复算每一帧是否跨过预热边界；不混用UTC和设备单调时钟进行相减。
未找到本轮adb_resources.csv或device_monitor_metadata.json：手机run目录仅两个文件，应用内部files仅profileInstalled，工作区experiments中也无资源CSV。资源监测由电脑脚本单独采集，不会由手机自动生成；无法事后恢复本轮CPU/PSS时序，不以当前资源值冒充历史记录。
结论：视觉帧数据已取回且结构完整、可用于本轮视觉指标；不是完整资源/环境基线。无需因本次电脑空目录重测；若本轮必须包含同步CPU/PSS，需要另行获得用户授权补测并保留当前轮。未执行性能汇总或生成实验图。

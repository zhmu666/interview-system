from pathlib import Path
import json
from PIL import Image,ImageDraw,ImageFont
names=['视频采集','图像预处理','人脸检测与特征预处理','面部表情识别','头部姿态估计','音频采集','音频预处理','语音识别','多模态对齐与汇总','训练反馈与展示']
groups=['音视频采集','视觉分析','视觉分析','视觉分析','视觉分析','音视频采集','音频分析','音频分析','多模态汇总','反馈展示']
roles=['采集视频帧、时间戳和帧序号','方向、尺寸及格式预处理','向M4提供人脸区域或特征，向M5提供关键点及参数','输出Blendshapes等可观察动作特征，不推断真实情绪','输出Yaw、Pitch、Roll','采集PCM和时间戳','格式整理及重采样','输出带时间信息的文本','按视频帧和音频片段时间戳对齐M4、M5、M8','生成训练反馈并在Android展示']
mods=[dict(id=f'M{i+1}',name=n,development_module=groups[i],deployment='fixed_local' if i in [0,5,9] else 'local_or_remote',status='not_implemented',responsibility=roles[i],input_contract='timestamp/session_id及上游数据（后续细化）',output_contract=roles[i]) for i,n in enumerate(names)]
Path('contracts/modules.json').write_text(json.dumps(mods,ensure_ascii=False,indent=2),encoding='utf8')
p=Path('server/app/main.py');s=p.read_text(encoding="utf8");s='import json\nfrom pathlib import Path\n'+s;s=s.replace('    status: str = "definition_pending"','    status: str = "not_implemented"\n    responsibility: str\n    input_contract: str\n    output_contract: str');s=s.replace('return Envelope(message="十节点编号已保留；业务定义待项目组提供", data=[Module(id=f"M{i}") for i in range(1,11)])','return Envelope(data=[Module(**m) for m in json.loads((Path(__file__).resolve().parents[2] / "contracts" / "modules.json").read_text(encoding="utf8"))])');s=s.replace('parents[2] / "contracts"','parents[2] / "contracts"');p.write_text(s,encoding='utf8')
font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',25)
charts={
'architecture_overview':('系统总体架构（第一阶段）',['Android / Kotlin / Compose','HTTP + JSON → FastAPI / Python','contracts/api.md + modules.json：公共契约','已实现：健康检查 / Session / 模块清单','业务算法与计算切分：尚未实现']),
'request_flow':('创建会话请求流程',['用户点击创建 → ViewModel 协程','Dispatchers.IO → POST /api/v1/sessions','FastAPI 校验请求 → UUID + UTC 时间','统一 JSON 响应 → 页面显示真实 Session ID','超时或HTTP失败 → 页面错误状态']),
'module_overview':('五个开发模块与十个逻辑节点',['音视频采集：M1 视频采集 / M6 音频采集','视觉分析：M2 预处理 / M3 人脸 / M4 动作特征 / M5 姿态','音频分析：M7 预处理 / M8 语音识别','多模态汇总：M9 时间戳对齐','反馈展示：M10 本地反馈','以上业务算法均未实现；本阶段提供注册定义'])}
for key,(title,lines) in charts.items():
 im=Image.new('RGB',(1250,650),'#f1f5f9');d=ImageDraw.Draw(im);d.text((35,25),title,font=font,fill='#0f172a')
 for i,line in enumerate(lines):
  y=90+i*80;d.rounded_rectangle((25,y,1225,y+64),radius=10,fill='white',outline='#94a3b8');d.text((40,y+15),line,font=font,fill='#1e293b')
 im.save('docs/report-assets/'+key+'.png')
 Path('docs/report-assets/'+key+'.mmd').write_text('flowchart TD\n'+ '\n'.join(f' N{i}["{line}"]' for i,line in enumerate(lines))+'\n'+'\n'.join(f' N{i} --> N{i+1}' for i in range(len(lines)-1)) if key!='module_overview' else 'flowchart TD\n ROOT[五个业务模块：算法未实现]\n'+'\n'.join(f' ROOT --> N{i}["{line}"]' for i,line in enumerate(lines[:-1])),encoding='utf8')



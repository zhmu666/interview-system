"""Rebuild static architecture views and the Part A latency chart for SAD V1.0."""
from pathlib import Path
import csv
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import FancyBboxPatch

plt.rcParams.update({"font.sans-serif":["Microsoft YaHei","SimHei","DejaVu Sans"],
                     "axes.unicode_minus":False, "font.size":12})
root = Path(__file__).resolve().parents[2]
out = root/"docs/report-assets"
out.mkdir(parents=True, exist_ok=True)
navy, teal, gold = "#153652", "#00796F", "#AD591C"
colors = {navy:"#EDF4FB",teal:"#E5F5F1",gold:"#FFF2DF"}


def canvas(h=4):
    global ax
    fig, ax = plt.subplots(figsize=(12,h))
    fig.subplots_adjust(0,0,1,1)
    ax.set(xlim=(0,12),ylim=(0,h))
    ax.axis("off")


def save(name):
    plt.savefig(out/(name+".png"),dpi=190,facecolor="white")
    plt.close()


def box(x,y,s,w=2.4,h=.86,c=navy):
    ax.add_patch(FancyBboxPatch((x-w/2,y-h/2),w,h,boxstyle="round,pad=0.005,rounding_size=.08",
                               linewidth=1.3,edgecolor=c,facecolor=colors[c]))
    ax.text(x,y,s,ha="center",va="center",color=c,fontsize=13,linespacing=1.45)


def arrow(x,y,a,b,s="",color=navy,dash=False):
    ax.annotate("",(a,b),(x,y),arrowprops=dict(arrowstyle="-|>",lw=1.6,mutation_scale=16,
                color=color,linestyle="--" if dash else "-",shrinkA=0,shrinkB=0))
    if s:
        ax.text((x+a)/2,(y+b)/2+.10,s,ha="center",va="bottom",fontsize=11.8,color=color,
                bbox=dict(facecolor="white",pad=0.7,edgecolor="none"))


canvas(4.1)
box(6,3.45,"表现层    Compose  /  VisionAnalysisScreen  /  VisionViewModel",11.55)
box(6,2.08,"领域层    InterviewModels  /  AdaptivePartitionDecider  /  MultimodalAligner  /  InterviewFeedbackEngine",11.55,c=teal)
box(3.05,.65,"视觉与网络    PartitionedVisionRepository\nFaceLandmarkerProcessor  /  RemoteVisionClient",5.65,1.05)
box(8.95,.65,"采集与监测    AudioCaptureManager\nRuntimeStateMonitor  /  BenchmarkControl",5.65,1.05)
for x in (3.05,8.95):
    arrow(x,3.02,x,2.52)
    arrow(x,1.18,x,1.64)
save("architecture_overview")

canvas(3.5)
for x,y,s in [(1.2,1.75,"CameraX"),(3.95,1.75,"ImagePreprocessor"),(6.95,1.75,"FaceLandmarker\nProcessor"),(10.38,2.68,"BlendshapeExtractor"),(10.38,.82,"HeadPoseEstimator")]:
    box(x,y,s,2.12 if x<2 else 2.76,1.04)
arrow(2.28,1.75,2.55,1.75)
arrow(5.35,1.75,5.55,1.75)
arrow(8.35,1.75,8.99,2.68)
arrow(8.35,1.75,8.99,.82)
save("vision_module_mapping")

canvas(4.45)
for y,labels,c in [(3.71,["M1   视频采集","M2   图像预处理","M3   共享推理"],navy),
                   (.69,["M6   音频采集","M7   波形转换","M8   可选识别"],gold)]:
    for x,label in zip((1.03,3.46,5.89),labels):
        box(x,y,label,1.92,.91,c)
    arrow(2.01,y,2.48,y,color=c)
    arrow(4.44,y,4.91,y,color=c)
box(8.35,3.71,"M4   动作排序",1.94,.91)
box(8.35,2.20,"M5   头部姿态",1.94,.91)
box(8.35,.69,"M9   窗口对齐",1.94,.91,teal)
box(10.95,2.2,"M10   展示\n训练反馈",1.85,1.09,teal)
arrow(6.87,3.71,7.36,3.71)
arrow(5.89,3.24,7.36,2.2)
arrow(6.87,.69,7.36,.69,color=gold)
arrow(8.35,1.73,8.35,1.16,color=teal)
ax.plot([9.34,9.65,9.65],[3.71,3.71,.69],lw=1.5,color=teal)
arrow(9.65,.69,9.34,.69,color=teal)
arrow(9.34,.94,10.68,1.64,color=teal)
ax.text(.11,2.46,"视觉计算在 Android 与服务端之间切分",color=navy,fontsize=14)
ax.text(.11,1.93,"音频与时间窗汇总留在移动端",color=gold,fontsize=14)
save("module_overview")

canvas(3.65)
for x,y,title in [(1,1.8,"M1   采集\n2.00 / 固定"),(3.32,1.8,"M2   转换\n4.06 / 2.50"),(5.65,1.8,"M3   推理\n23.93 / 8.15"),
                  (8.34,2.89,"M4   动作\n0.07 / 0.44"),(8.34,.72,"M5   姿态\n0.08 / 0.08"),(11,1.8,"M10   反馈\n9.89 / 固定")]:
    box(x,y,title,1.8,1.1,teal if x in (1,11) else navy)
arrow(1.91,1.8,2.4,1.8)
arrow(4.23,1.8,4.73,1.8)
for y in (2.89,.72):
    arrow(6.56,1.8,7.43,y)
    arrow(9.25,y,10.09,1.8)
for x,y,s in [(2.16,2.55,"62 362 B"),(4.49,2.55,"22 323 B"),(6.54,3.01,"29 000 B"),(6.54,.53,"3 356 B"),(10.11,3.01,"350 B"),(10.11,.53,"200 B")]:
    ax.text(x,y,s,ha="center",color=gold,fontsize=12)
ax.text(.15,.18,"节点内为本地 / 远程耗时（ms）    ·    边标注为建模字节数",color=navy)
save("vision_dataflow")

canvas(4.85)
for x,y,s,c in [(1.6,4.14,"CameraX\n前置帧输入",navy),(6,4.14,"切分执行器\nPartitionedVisionRepository",navy),
                (10.4,4.14,"本地 MediaPipe\n共享视觉推理",navy),(1.6,2.42,"状态监测器\nRuntimeStateMonitor",teal),
                (6,2.42,"决策器\nAdaptivePartitionDecider",teal),(10.4,2.42,"Compose 反馈\n基准与切换日志",teal),
                (1.6,.70,"远程客户端\nRemoteVisionClient",gold),(6,.70,"FastAPI 网关\nWebSocket + 限速仿真",gold),(10.4,.7,"服务端推理\nVisionInferenceService",gold)]:
    box(x,y,s,3.02,1.06,c)
arrow(3.13,4.14,4.47,4.14,"帧")
arrow(7.53,4.14,8.87,4.14,"本地")
arrow(10.4,3.60,10.4,2.96)
arrow(3.13,2.42,4.47,2.42,"快照",teal)
arrow(6,2.96,6,3.6,"模式",teal)
arrow(7.53,2.42,8.87,2.42,"事件",teal)
arrow(1.6,1.24,1.6,1.88,"往返样本",teal)
arrow(3.13,.85,4.47,.85,"WS 载荷",gold)
arrow(4.47,.42,3.13,.42,color=gold)
arrow(7.53,.85,8.87,.85,"调用",gold)
arrow(8.87,.42,7.53,.42,color=gold)
ax.plot([4.48,3.30,3.30,2.77],[3.8,3.31,1.57,1.57],color=gold,lw=1.4,ls="--")
ax.plot([7.53,8.35,8.35,10.4],[.70,.70,1.59,1.59],color=gold,lw=1.25,ls="--")
arrow(10.4,1.59,10.4,1.88,"结果",gold,True)
arrow(2.77,1.57,2.77,1.25,color=gold,dash=True)
save("vision_pipeline")

canvas(3.8)
for x,s,c in [(1.92,"«Android 终端»\nV2307A  /  PA2511\n\nAPK、摄像头、录音\n推理模型与切分决策",navy),
              (10.08,"«边缘服务主机»\nPython  /  Uvicorn\n\nFastAPI 端口 8000\n仿真器、模型推理",gold)]:
    box(x,2.42,s,3.56,2.42,c)
arrow(3.72,2.6,8.28,2.6,"HTTP  /  WebSocket",navy)
arrow(8.28,2.19,3.72,2.19,color=navy)
box(6,.60,"«采集与分析工作站»    ADB 采样、CSV 统计、最小割求解及绘图",8.6,.88,teal)
arrow(2.2,1.2,2.2,1.05)
ax.text(.22,.5,"USB / ADB",color=teal)
save("deployment")

canvas(4.6)
names=["分析线程","WS 客户端","FastAPI 网关","推理服务"]
for x,s in zip((1.5,4.5,7.5,10.5),names):
    box(x,4.18,s,2.68,.64)
    ax.plot([x,x],[.12,3.86],color="#91A8B9",ls="--",lw=1)
for i,(a,b,s) in enumerate([(1.5,4.5,"按模式编码"),(4.5,7.5,"帧头 + 载荷"),(7.5,10.5,"上行延时后调用"),
                            (10.5,7.5,"结果与耗时"),(7.5,4.5,"下行延时后回传 JSON"),(4.5,1.5,"按帧号匹配并回调")]):
    arrow(a,3.35-i*.61,b,3.35-i*.61,s,teal if i>=3 else navy,i>=3)
save("request_flow")

with (root/"experiments/results/summary/archive_runs.csv").open(encoding="utf-8-sig") as f:
    rows=[r for r in csv.DictReader(f) if r["kind"]=="visual_baseline"]
fig,ax=plt.subplots(figsize=(11,3.75))
for key,col in zip(("p50","p90","p99"),(teal,navy,gold)):
    ax.plot([r["scenario"]+"-"+r["repeat"] for r in rows],[float(r[key]) for r in rows],
            lw=2,marker="o",color=col,label=key.upper())
ax.legend(loc="upper center",ncol=3,frameon=False)
ax.set_ylim(25,102)
ax.set_ylabel("反馈延迟（ms）")
ax.grid(axis="y",alpha=.25)
fig.tight_layout()
save("baseline")


canvas(4.1)
box(1.5,2.1,"前置采集\nCameraX",2.62,1.2)
box(6,3.25,"端侧推理    /    低延迟优先",4.32,1.02,teal)
box(6,.95,"端云协同    /    端侧减载",4.32,1.02,gold)
box(10.5,2.1,"训练反馈\n姿态与动作",2.62,1.2)
arrow(2.83,2.35,3.82,3.25,color=teal)
arrow(2.83,1.85,3.82,.95,color=gold)
arrow(8.18,3.25,9.17,2.35,color=teal)
arrow(8.18,.95,9.17,1.85,color=gold)
arrow(5.85,2.73,5.85,1.48,color=gold)
arrow(6.15,1.48,6.15,2.73,color=teal)
ax.text(5.59,2.09,"负载升高且网络良好",ha="right",color=gold,va="center",fontsize=13)
ax.text(6.42,2.09,"网络劣化",ha="left",color=teal,va="center",fontsize=13)
save("cover")

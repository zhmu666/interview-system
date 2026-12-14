import csv,shutil
from pathlib import Path
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
plt.rcParams['font.sans-serif']=['Microsoft YaHei','SimHei','DejaVu Sans'];plt.rcParams['axes.unicode_minus']=False
ROOT=Path('experiments/results');OUT=ROOT/'charts';ASSETS=Path('docs/report-assets')
def read(name):
 p=ROOT/'summary'/name
 return list(csv.DictReader(p.open(encoding='utf-8-sig'))) if p.exists() else []
def save(name,title,ylabel,groups):
 if not groups:return
 fig,ax=plt.subplots(figsize=(9,5));ax.boxplot(list(groups.values()),tick_labels=list(groups));ax.set(title=title,ylabel=ylabel,xlabel='场景 / 指标');ax.grid(axis='y',alpha=.3)
 fig.text(.02,.01,'来源：真实设备CSV；样本量 '+str({k:len(v) for k,v in groups.items()}),fontsize=8);fig.tight_layout(rect=[0,.06,1,1]);OUT.mkdir(parents=True,exist_ok=True);fig.savefig(OUT/(name+'.png'),dpi=180);plt.close(fig);shutil.copy2(OUT/(name+'.png'),ASSETS/(name+'.png'))
def main():
 ASSETS.mkdir(parents=True,exist_ok=True)
 t=read('throughput_summary.csv');l=read('latency_summary.csv');r=read('resource_summary.csv')
 t,l,r=([row for row in rows if row["kind"]=="visual_baseline" and row["device"]=="V2307A"] for rows in (t,l,r))
 ids={row["run_id"] for row in t}
 if not t:print('No completed real runs; no charts generated');return
 groups={}
 for meta in (ROOT/'raw').rglob('run_metadata.json'):
  import json
  m=json.loads(meta.read_text(encoding='utf-8-sig'))
  if m['run_id'] not in ids:continue
  p=meta.with_name('vision_frames.csv')
  if p.exists():groups.setdefault(m['scenario'],[]).extend(float(x['total_processing_ms']) for x in csv.DictReader(p.open(encoding='utf-8-sig')) if x['failed']=='false')
 save('vision_latency_distribution','本地视觉处理链路延迟分布','耗时（ms）',{k:v for k,v in groups.items() if v})
 for name,title,field,unit in [('vision_throughput_fps','有效处理帧率','fps','FPS（帧/秒）'),('vision_jitter','连续结果间隔抖动','jitter_ms','间隔标准差（ms）'),('face_detection_rate','人脸检测成功率','face_detection_rate','比例（0—1）')]:
  g={}
  for row in t:
   if row[field]:g.setdefault(row['scenario'],[]).append(float(row[field]))
  save(name,title,unit,g)
 g={}
 for row in l:
  if row['metric']=='e2e_render_ms':
   for key in ['p50','p90','p99']:
    if row[key]:g.setdefault(row['scenario']+' '+key,[]).append(float(row[key]))
 save('vision_latency_percentiles','各轮本地端到端延迟分位数','耗时（ms）',g)
 if r:
  fig,axes=plt.subplots(1,2,figsize=(10,5))
  for ax,metric,unit in zip(axes,['cpu_percent','pss_kb'],['CPU（100%=单核）','PSS（KB）']):
   rows=[x for x in r if x['metric']==metric and x['mean']];ax.bar([x['scenario']+'-'+x['repeat'] for x in rows],[float(x['mean']) for x in rows]);ax.set_ylabel(unit);ax.tick_params(axis='x',rotation=45)
  fig.suptitle('应用进程资源使用（各轮均值）');fig.tight_layout();OUT.mkdir(exist_ok=True);fig.savefig(OUT/'vision_resource_usage.png',dpi=180);plt.close(fig);shutil.copy2(OUT/'vision_resource_usage.png',ASSETS/'vision_resource_usage.png')
if __name__=='__main__':main()

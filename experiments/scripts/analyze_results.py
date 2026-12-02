"""Analyze only completed real runs; no synthetic fallback."""
import argparse,csv,json,statistics,math
from pathlib import Path
METRICS=['image_conversion_ms','mediapipe_inference_ms','m4_postprocess_ms','m5_postprocess_ms','total_processing_ms','analyzer_receive_to_result_ms']
def percentile(xs,p):
 xs=sorted(xs);k=(len(xs)-1)*p;lo=int(k);return xs[lo]+(xs[min(lo+1,len(xs)-1)]-xs[lo])*(k-lo)
def stats(xs):
 return dict(mean=statistics.mean(xs),p50=percentile(xs,.5),p90=percentile(xs,.9),p99=percentile(xs,.99),std=statistics.pstdev(xs)) if xs else dict.fromkeys(['mean','p50','p90','p99','std'],None)
def write(path,rows):
 if not rows:return
 with path.open('w',newline='',encoding='utf-8-sig') as f:
  w=csv.DictWriter(f,fieldnames=list(rows[0]));w.writeheader();w.writerows(rows)
def analyze(root,out):
 latency=[];throughput=[];resources=[]
 for meta in root.rglob('run_metadata.json'):
  m=json.loads(meta.read_text(encoding='utf-8-sig'))
  monitor=meta.with_name('device_monitor_metadata.json')
  if monitor.exists() and json.loads(monitor.read_text(encoding='utf8')).get('record_purpose')=='resource_supplement':continue
  if not m.get('complete'):continue
  file=meta.with_name('vision_frames.csv')
  if not file.exists():continue
  rows=list(csv.DictReader(file.open(encoding='utf-8-sig')));good=[r for r in rows if r['failed']=='false'];base={k:m[k] for k in ['run_id','scenario','repeat']}
  for metric in METRICS:
   values=[float(r[metric]) for r in good if math.isfinite(float(r[metric]))]
   latency.append(dict(base,metric=metric,n=len(values),**stats(values)))
  intervals=[float(r['result_interval_ms']) for r in good if r['result_interval_ms']]
  face=sum(r['face_detected']=='true' for r in good)
  throughput.append(dict(base,total_frames=len(rows),valid_frames=len(good),face_frames=face,no_face_frames=len(good)-face,failed_frames=len(rows)-len(good),dropped_frames='unknown',fps=len(good)/m['measurement_duration_s'],face_detection_rate=face/len(good) if good else None,jitter_ms=statistics.pstdev(intervals) if intervals else None))
  resource=meta.with_name('adb_resources.csv')
  if resource.exists():
   rr=[r for r in csv.DictReader(resource.open(encoding='utf-8-sig')) if r.get('in_formal_window','true')=='true']
   for metric in ['cpu_percent','pss_kb']:
    xs=[float(r[metric]) for r in rr if r.get(metric)]
    resources.append(dict(base,metric=metric,n=len(xs),mean=statistics.mean(xs) if xs else None,peak=max(xs) if xs else None))
 out.mkdir(parents=True,exist_ok=True);write(out/'latency_summary.csv',latency);write(out/'throughput_summary.csv',throughput);write(out/'resource_summary.csv',resources)
 print(f'Completed runs: {len(throughput)}; no data -> no result tables')
 return throughput
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('--raw',type=Path,default=Path('experiments/results/raw'));p.add_argument('--out',type=Path,default=Path('experiments/results/summary'));a=p.parse_args();analyze(a.raw,a.out)

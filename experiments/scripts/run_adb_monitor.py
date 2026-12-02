"""Wait for a NEW app run, sample without starting an experiment. Refuse overwrite."""
import argparse,subprocess,time,csv,re,json
from pathlib import Path

def main():
 p=argparse.ArgumentParser();p.add_argument('--adb',default='adb');p.add_argument('--serial',required=True);p.add_argument('--out',type=Path,default=Path('experiments/results/raw'));p.add_argument('--purpose',choices=['visual_baseline','resource_supplement'],default='visual_baseline');a=p.parse_args()
 def shell(*args):
  r=subprocess.run([a.adb,'-s',a.serial,'shell',*args],capture_output=True,text=True,timeout=10)
  if r.returncode:raise RuntimeError(r.stderr.strip())
  return r.stdout.strip()
 def marker():
  try:return json.loads(shell('cat','/sdcard/Android/data/edu.interview/files/Documents/active_run.json'))
  except (RuntimeError,json.JSONDecodeError):return None
 def uptime():return float(shell('cat','/proc/uptime').split()[0])*1e9
 initial=marker();old=initial.get('run_id') if initial else None
 print('READY: waiting for a NEW run. Now start the phone experiment. Ctrl+C cancels.',flush=True)
 while True:
  m=marker()
  if m and m['run_id']!=old and not m['complete']:break
  time.sleep(.25)
 run=m['run_id'];folder=a.out/run;folder.mkdir(parents=True,exist_ok=True)
 path=folder/'adb_resources.csv';start=m['measurement_start_elapsed_ns'];end=m['measurement_end_elapsed_ns']
 if path.exists():raise SystemExit('Refusing to overwrite resource CSV')
 hz=int(shell('getconf','CLK_TCK'));pid=shell('pidof','edu.interview').split()[0];previous=None
 meta={'run_id':run,'record_purpose':a.purpose,'measurement_start_elapsed_ns':start,'measurement_end_elapsed_ns':end,'device_clock':'/proc/uptime BOOTTIME, 0.01s resolution; bracketed ADB commands','battery_before':shell('dumpsys','battery'),'thermal_before':shell('dumpsys','thermalservice'),'clock_ticks':hz,'samples':0}
 print('Monitoring '+run,flush=True)
 try:
  with path.open('x',newline='',encoding='utf8') as f:
   w=csv.writer(f);w.writerow(['run_id','device_sample_start_ns','device_sample_end_ns','cpu_interval_start_ns','cpu_percent','pss_kb','in_formal_window'])
   while True:
    begin=uptime()
    if begin>end:break
    stat=shell('cat',f'/proc/{pid}/stat');fields=stat[stat.rindex(')')+2:].split();ticks=int(fields[11])+int(fields[12]);cpuTime=uptime();cpu='';prevTime=previous[0] if previous else None
    if previous and cpuTime>previous[0]:cpu=100*(ticks-previous[1])/hz/((cpuTime-previous[0])/1e9)
    previous=(cpuTime,ticks)
    mem=shell('dumpsys','meminfo',pid);match=re.search(r'TOTAL PSS:\s*(\d+)',mem) or re.search(r'^\s*TOTAL\s+(\d+)',mem,re.M);finish=uptime()
    inside=begin>=start and finish<=end and prevTime is not None and prevTime>=start
    w.writerow([run,begin,finish,prevTime if prevTime else '',cpu,match.group(1) if match else '',str(inside).lower()]);f.flush();meta['samples']+=1
    time.sleep(max(0,1-(finish-begin)/1e9))
  meta['finished_normally']=True
 except KeyboardInterrupt:meta['finished_normally']=False
 finally:
  meta.update(battery_after=shell('dumpsys','battery'),thermal_after=shell('dumpsys','thermalservice'))
  (folder/'device_monitor_metadata.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),encoding='utf8')
 print('Saved '+str(folder))
if __name__=='__main__':main()

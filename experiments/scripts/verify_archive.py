"""Recalculate the original December 3 cohort and check the published summaries."""
from pathlib import Path
import csv
import hashlib
import json
import math
import statistics
from itertools import groupby

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "experiments/results"
OUT = DATA / "summary"


def read(path):
    with path.open(encoding="utf-8-sig") as f:
        return list(csv.DictReader(f))


def main():
    model = ROOT / "android/app/src/main/assets/face_landmarker.task"
    sha = hashlib.sha256(model.read_bytes()).hexdigest()
    runs = []
    events = []
    for summary in read(OUT / "throughput_summary.csv"):
        rid = summary["run_id"]
        folder = DATA / "raw" / rid
        m = json.loads((folder/"run_metadata.json").read_text(encoding="utf-8"))
        if not m["started_at"].startswith("2026-12-03"):
            continue
        frames = read(folder / "vision_frames.csv")
        samples = read(folder / "adb_resources.csv")
        assert m["complete"] and m["model_sha256"] == sha and m["run_id"] == rid
        assert m["warmup_s"] == 5 and m["measurement_duration_s"] == 60
        assert all(f["run_id"] == rid for f in frames + samples)
        valid = [f for f in frames if f["failed"] == "false"]
        xs = [float(f["e2e_render_ms"]) for f in valid]
        assert all(math.isfinite(x) and x >= 0 for x in xs)
        q = statistics.quantiles(xs, n=100, method="inclusive")
        r = next(r for r in read(OUT/"latency_summary.csv") if r["run_id"] == rid and r["metric"] == "e2e_render_ms")
        assert math.isclose(q[89], float(r["p90"])) and int(r["n"]) == len(xs)
        assert math.isclose(len(xs)/60, float(summary["fps"]))
        cpu = [float(f["cpu_percent"]) for f in samples if f["in_formal_window"] == "true" and f["cpu_percent"]]
        pss = [float(f["pss_kb"]) for f in samples if f["in_formal_window"] == "true" and f["pss_kb"]]
        for key, values in [("cpu_percent", cpu), ("pss_kb", pss)]:
            resource = next(r for r in read(OUT/"resource_summary.csv") if r["run_id"] == rid and r["metric"] == key)
            assert math.isclose(statistics.mean(values),float(resource["mean"]))
        upload = sum(int(f.get("upload_bytes",0)) for f in frames)
        assert math.isclose(upload*8/60000,float(summary["uplink_kbps"]))
        runs.append(dict(**summary,mean=statistics.mean(xs),p50=q[49],p90=q[89],p99=q[98],
                         cpu=statistics.mean(cpu),cpu_n=len(cpu),pss=statistics.mean(pss)/1024,
                         up=upload/len(frames),down=statistics.mean(int(f.get("download_bytes",0)) for f in frames),
                         over300=sum(x>300 for x in xs)))
        if summary["kind"] == "dynamic":
            t = m["measurement_start_elapsed_ns"]
            for mode, group in groupby(valid, key=lambda row: row["partition_mode"]):
                group = list(group)
                times = [float(row["e2e_render_ms"]) for row in group]
                print(mode,len(group), "first result (s)", round((int(group[0]["result_elapsed_ns"])-t)/1e9,3),
                      "p90", round(statistics.quantiles(times,n=10,method="inclusive")[8],2))
            for event in read(folder/"partition_switches.csv"):
                at = int(event["timestamp_ns"])
                next_result = next(int(f["result_elapsed_ns"]) for f in valid
                                   if f["partition_mode"] == event["to_mode"] and int(f["result_elapsed_ns"]) >= at)
                events.append(dict(**event, time_s=(at-t)/1e9, next_result_ms=(next_result-at)/1e6))
    assert len(runs) == 20 and len(events) == 2
    assert len({r["run_id"] for r in runs}) == 20
    for key, rows in [("archive_runs",runs),("archive_switches",events)]:
        with (OUT/(key+".csv")).open("w",newline="",encoding="utf-8-sig") as f:
            w = csv.DictWriter(f,fieldnames=list(rows[0]))
            w.writeheader()
            w.writerows(rows)
    print("20 runs,",sum(int(r["total_frames"]) for r in runs),"frames,",
          sum(int(r["failed_frames"]) for r in runs),"recorded failures; model SHA256",sha)


if __name__ == "__main__":
    main()

"""Audit charge-counter direction and normalize CPU and transfer by valid frames."""
import csv
import json
from pathlib import Path

RESULTS = Path(__file__).resolve().parents[1] / "results"


def battery(text):
    return {k.strip(): v.strip() for k, v in (line.split(":", 1) for line in text.splitlines() if ":" in line)}


def main():
    summary = RESULTS / "summary"
    with (summary / "archive_runs.csv").open(encoding="utf-8-sig") as src:
        runs = list(csv.DictReader(src))
    rows = []
    for run in runs:
        rid = run["run_id"]
        meta = json.loads((RESULTS / "raw" / rid / "device_monitor_metadata.json").read_text(encoding="utf8"))
        if meta["run_id"] != rid:
            raise ValueError(f"Monitor and run IDs differ: {rid}")
        before, after = (battery(meta["battery_" + phase]) for phase in ("before", "after"))
        delta = int(after["Charge counter"]) - int(before["Charge counter"])
        cpu = float(run["cpu"])
        fps = float(run["fps"])
        traffic = (float(run["up"]) + float(run["down"])) * int(run["total_frames"]) / int(run["valid_frames"])
        rows.append(dict(run_id=rid, status_before=before["status"], status_after=after["status"],
                         charge_delta_uAh=delta, cpu_core_seconds_per_second=round(cpu / 100, 5),
                         cpu_core_ms_per_valid_frame=round(10 * cpu / fps, 3),
                         app_bytes_per_valid_frame=round(traffic, 3)))
    with (summary / "resource_tradeoff.csv").open("w", newline="", encoding="utf-8-sig") as out:
        writer = csv.DictWriter(out, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    charging = sum(r["status_before"] == r["status_after"] == "2" and r["charge_delta_uAh"] > 0 for r in rows)
    print(f"{charging}/{len(rows)} runs charging at both samples with increased charge. No device joule estimate.")


if __name__ == "__main__":
    main()

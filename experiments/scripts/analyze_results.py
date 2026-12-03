"""Analyze only completed real runs; no synthetic fallback."""

import argparse
import csv
import json
import math
import statistics
from pathlib import Path

METRICS = [
    "image_conversion_ms",
    "mediapipe_inference_ms",
    "m4_postprocess_ms",
    "m5_postprocess_ms",
    "total_processing_ms",
    "analyzer_receive_to_result_ms",
    "e2e_render_ms",
    "network_rtt_ms",
    "remote_compute_ms",
    "simulated_network_ms",
]


def percentile(xs: list[float], p: float) -> float:
    ordered = sorted(xs)
    k = (len(ordered) - 1) * p
    lo = int(k)
    hi = min(lo + 1, len(ordered) - 1)
    return ordered[lo] + (ordered[hi] - ordered[lo]) * (k - lo)


def stats(xs: list[float]) -> dict[str, float | None]:
    if not xs:
        return dict.fromkeys(["mean", "p50", "p90", "p99", "std"], None)
    return {
        "mean": statistics.mean(xs),
        "p50": percentile(xs, 0.5),
        "p90": percentile(xs, 0.9),
        "p99": percentile(xs, 0.99),
        "std": statistics.pstdev(xs),
    }


def write_csv(path: Path, rows: list[dict]) -> None:
    if not rows:
        return
    with path.open("w", newline="", encoding="utf-8-sig") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def _finite_float(raw: str | None) -> float | None:
    if not raw:
        return None
    try:
        value = float(raw)
    except ValueError:
        return None
    return value if math.isfinite(value) else None


def analyze(root: Path, out: Path) -> list[dict]:
    latency: list[dict] = []
    throughput: list[dict] = []
    resources: list[dict] = []

    for meta_path in root.rglob("run_metadata.json"):
        meta = json.loads(meta_path.read_text(encoding="utf-8-sig"))
        monitor_path = meta_path.with_name("device_monitor_metadata.json")
        if monitor_path.exists():
            monitor_meta = json.loads(monitor_path.read_text(encoding="utf8"))
            if monitor_meta.get("record_purpose") == "resource_supplement":
                continue
        if not meta.get("complete"):
            continue

        csv_path = meta_path.with_name("vision_frames.csv")
        if not csv_path.exists():
            continue

        with csv_path.open(encoding="utf-8-sig") as f:
            rows = list(csv.DictReader(f))
        good = [r for r in rows if r.get("failed") == "false"]
        base = {
            "run_id": meta["run_id"],
            "scenario": meta["scenario"],
            "repeat": meta["repeat"],
            "partition_mode": meta.get("partition_mode", "LOCAL_ALL"),
            "network_profile": meta.get("network_profile", "UNLIMITED"),
        }

        for metric in METRICS:
            values = [
                v for r in good if (v := _finite_float(r.get(metric))) is not None
            ]
            if values:
                latency.append({"metric": metric, "n": len(values), **base, **stats(values)})

        intervals = [
            v for r in good if (v := _finite_float(r.get("result_interval_ms"))) is not None
        ]
        face_count = sum(r.get("face_detected") == "true" for r in good)
        total_up_bytes = sum(
            v for r in good if (v := _finite_float(r.get("upload_bytes"))) is not None
        )
        duration_s = float(meta["measurement_duration_s"])
        uplink_kbps = (total_up_bytes * 8.0 / 1000.0) / duration_s if duration_s > 0 else 0.0
        throughput.append(
            {
                **base,
                "total_frames": len(rows),
                "valid_frames": len(good),
                "face_frames": face_count,
                "no_face_frames": len(good) - face_count,
                "failed_frames": len(rows) - len(good),
                "dropped_frames": "unknown",
                "fps": len(good) / duration_s,
                "face_detection_rate": face_count / len(good) if good else None,
                "jitter_ms": statistics.pstdev(intervals) if intervals else None,
                "uplink_kbps": uplink_kbps,
            }
        )

        resource_path = meta_path.with_name("adb_resources.csv")
        if resource_path.exists():
            with resource_path.open(encoding="utf-8-sig") as f:
                resource_rows = [
                    r
                    for r in csv.DictReader(f)
                    if r.get("in_formal_window", "true") == "true"
                ]
            for metric in ["cpu_percent", "pss_kb"]:
                xs = [
                    v
                    for r in resource_rows
                    if (v := _finite_float(r.get(metric))) is not None
                ]
                resources.append(
                    {
                        **base,
                        "metric": metric,
                        "n": len(xs),
                        "mean": statistics.mean(xs) if xs else None,
                        "peak": max(xs) if xs else None,
                    }
                )

    out.mkdir(parents=True, exist_ok=True)
    write_csv(out / "latency_summary.csv", latency)
    write_csv(out / "throughput_summary.csv", throughput)
    write_csv(out / "resource_summary.csv", resources)
    print(f"Completed runs: {len(throughput)}")
    return throughput


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--raw", type=Path, default=Path("experiments/results/raw"))
    parser.add_argument("--out", type=Path, default=Path("experiments/results/summary"))
    args = parser.parse_args()
    analyze(args.raw, args.out)

"""Generate Part C dynamic re-partitioning timeline chart from a real run."""

import argparse
import json
import csv
import shutil
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt

plt.rcParams["font.sans-serif"] = ["Microsoft YaHei", "SimHei", "DejaVu Sans"]
plt.rcParams["axes.unicode_minus"] = False


def generate_timeline(run_dir: Path, out_name: str = "partc_dynamic_timeline.png") -> Path:
    frames_path = run_dir / "vision_frames.csv"
    with frames_path.open(encoding="utf-8-sig") as f:
        rows = [r for r in csv.DictReader(f) if r.get("failed") == "false"]
    if not rows:
        raise SystemExit("No valid frames found for timeline chart.")

    t0_ns = json.loads((run_dir / "run_metadata.json").read_text(encoding="utf-8-sig"))["measurement_start_elapsed_ns"]
    times_s = [(int(r["result_elapsed_ns"]) - t0_ns) / 1e9 for r in rows]
    e2e_ms = [float(r["e2e_render_ms"]) for r in rows]
    modes = [r["partition_mode"] for r in rows]

    fig, (ax1, ax2) = plt.subplots(2, 1, figsize=(11, 6.5), sharex=True)
    ax1.plot(times_s, e2e_ms, linewidth=1.1, color="#1c7ed6", label="端到端延迟 (ms)")
    ax1.axhline(200.0, color="#d9480f", linestyle="--", linewidth=1.0, label="观察线 200 ms")
    ax1.set_ylabel("端到端延迟（ms）")
    ax1.set_title("Part C 运行时动态重切分时间线（延迟与模式热切换）")
    ax1.grid(alpha=0.3)
    ax1.legend(loc="upper right")

    mode_num = [0 if m == "LOCAL_ALL" else 1 for m in modes]
    ax2.step(times_s, mode_num, where="post", linewidth=2.0, color="#2b8a3e", label="执行模式")
    ax2.set_yticks([0, 1])
    ax2.set_yticklabels(["LOCAL_ALL\n(全本地)", "SPLIT_AFTER_M2\n(云端卸载)"])
    ax2.set_xlabel("测量时间（秒）")
    ax2.grid(alpha=0.3)

    res_path = run_dir / "adb_resources.csv"
    if res_path.exists():
        with res_path.open(encoding="utf-8-sig") as f:
            r_rows = [r for r in csv.DictReader(f) if r.get("cpu_percent") and r["in_formal_window"] == "true"]
        if r_rows:
            ax2_cpu = ax2.twinx()
            r_t0 = t0_ns
            r_times = [(float(r["device_sample_start_ns"]) - r_t0) / 1e9 for r in r_rows]
            cpu_vals = [float(r["cpu_percent"]) for r in r_rows]
            ax2_cpu.plot(r_times, cpu_vals, color="#5f3dc4", alpha=0.75, linestyle="-.", label="CPU (%)")
            ax2_cpu.set_ylabel("端侧 CPU 占用（%）", color="#5f3dc4")

    charts_dir = Path("experiments/results/charts")
    assets_dir = Path("docs/report-assets")
    charts_dir.mkdir(parents=True, exist_ok=True)
    assets_dir.mkdir(parents=True, exist_ok=True)
    out_path = charts_dir / out_name
    fig.tight_layout()
    fig.savefig(out_path, dpi=180)
    plt.close(fig)
    shutil.copy2(out_path, assets_dir / out_name)
    return out_path


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("run_dir", type=Path)
    args = parser.parse_args()
    out = generate_timeline(args.run_dir)
    print(f"Saved timeline chart: {out}")

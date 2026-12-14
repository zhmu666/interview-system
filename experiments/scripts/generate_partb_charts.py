"""Generate Part B multi-factor comparison charts from real summary CSVs."""

import csv
import shutil
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt

plt.rcParams["font.sans-serif"] = ["Microsoft YaHei", "SimHei", "DejaVu Sans"]
plt.rcParams["axes.unicode_minus"] = False

SUMMARY_DIR = Path("experiments/results/summary")
CHARTS_DIR = Path("experiments/results/charts")
ASSETS_DIR = Path("docs/report-assets")


def _read_csv(name: str) -> list[dict]:
    p = SUMMARY_DIR / name
    if not p.exists():
        return []
    with p.open(encoding="utf-8-sig") as f:
        return list(csv.DictReader(f))


def _save(fig: plt.Figure, filename: str) -> None:
    CHARTS_DIR.mkdir(parents=True, exist_ok=True)
    ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    out = CHARTS_DIR / filename
    fig.tight_layout()
    fig.savefig(out, dpi=180)
    plt.close(fig)
    shutil.copy2(out, ASSETS_DIR / filename)


def main() -> None:
    throughput = _read_csv("throughput_summary.csv")
    latency = _read_csv("latency_summary.csv")
    resources = _read_csv("resource_summary.csv")

    part_b_rows = [
        r
        for r in throughput
        if r["scenario"] == "S1" and r["repeat"] == "1"
        and r["device"] == "V2307A" and r["kind"] != "dynamic"
    ]
    if not part_b_rows:
        print("No S1 run-1 rows found for Part B charts.")
        return

    e2e_p90 = {
        r["run_id"]: float(r["p90"])
        for r in latency
        if r["metric"] == "e2e_render_ms"
    }
    cpu_mean = {
        r["run_id"]: float(r["mean"])
        for r in resources
        if r["metric"] == "cpu_percent"
    }

    order = [
        ("LOCAL_ALL", "UNLIMITED", "全本地\n(无上传)"),
        ("REMOTE_ALL", "WIFI_20M", "全远程\n(20M)"),
        ("SPLIT_AFTER_M2", "WIFI_20M", "M2后切分\n(20M)"),
        ("SPLIT_AFTER_M3", "WIFI_20M", "M3后切分\n(20M)"),
        ("REMOTE_ALL", "4G_5M", "全远程\n(5M)"),
        ("SPLIT_AFTER_M2", "4G_5M", "M2后切分\n(5M)"),
        ("REMOTE_ALL", "WEAK_1M", "全远程\n(1M)"),
        ("SPLIT_AFTER_M2", "WEAK_1M", "M2后切分\n(1M)"),
    ]

    lookup = {}
    for r in part_b_rows:
        key = r["partition_mode"], r["network_profile"]
        if key in lookup:
            raise ValueError(f"Ambiguous run for {key}. Select a single static trial.")
        lookup[key] = r
    labels, p90_vals, kbps_vals, cpu_vals = [], [], [], []
    for mode, prof, label in order:
        row = lookup.get((mode, prof))
        if not row:
            continue
        rid = row["run_id"]
        labels.append(label)
        p90_vals.append(e2e_p90[rid])
        kbps_vals.append(float(row.get("uplink_kbps") or 0.0))
        cpu_vals.append(cpu_mean[rid])

    # 1. E2E Latency P90
    fig, ax = plt.subplots(figsize=(10, 5))
    bars = ax.bar(labels, p90_vals, color=["#2b8a3e" if v <= 200 else "#c92a2a" for v in p90_vals])
    ax.axhline(200.0, color="#d9480f", linestyle="--", linewidth=1.2, label="观察线 200 ms")
    ax.set_title("Part B 多因素端到端延迟对比（e2e_render_ms P90）")
    ax.set_ylabel("延迟（ms）")
    ax.grid(axis="y", alpha=0.3)
    ax.legend()
    for b, v in zip(bars, p90_vals):
        ax.text(b.get_x() + b.get_width() / 2, v + 12, f"{v:.1f}", ha="center", fontsize=8)
    _save(fig, "partb_latency_comparison.png")

    # 2. Uplink Bandwidth
    fig, ax = plt.subplots(figsize=(10, 5))
    bars = ax.bar(labels, kbps_vals, color="#1c7ed6")
    ax.set_title("Part B 不同切分与带宽下的上行流量占用")
    ax.set_ylabel("上行带宽（kbps）")
    ax.grid(axis="y", alpha=0.3)
    for b, v in zip(bars, kbps_vals):
        ax.text(b.get_x() + b.get_width() / 2, v + 80, f"{v:.0f}", ha="center", fontsize=8)
    _save(fig, "partb_bandwidth_comparison.png")

    # 3. Mobile CPU Load
    fig, ax = plt.subplots(figsize=(10, 5))
    bars = ax.bar(labels, cpu_vals, color="#5f3dc4")
    ax.set_title("Part B 不同切分配置下的手机端 CPU 占用对比（100%=单核满载）")
    ax.set_ylabel("CPU 平均占用（%）")
    ax.grid(axis="y", alpha=0.3)
    for b, v in zip(bars, cpu_vals):
        ax.text(b.get_x() + b.get_width() / 2, v + 3, f"{v:.1f}%", ha="center", fontsize=8)
    _save(fig, "partb_cpu_comparison.png")

    # 4. Cross-Device Comparison (SM8650 Phone vs SM4450 Tablet)
    phone_ids = {
        "全本地": "S1_1_11c7cc69-f5d5-4f07-90fc-f687da743ca0",
        "M2后切分(20M)": "SPLIT_AFTER_M2_WIFI_20M_S1_1_eccc1fb2-df35-499b-b1ef-dc8dfde376ca",
        "M2后切分(5M)": "SPLIT_AFTER_M2_4G_5M_S1_1_15d34dbf-3fc7-4580-8784-73887a13b51e",
    }
    tablet_ids = {
        "全本地": "LOCAL_ALL_UNLIMITED_S1_1_d7cf0dd9-3c61-404e-96d9-b0556145f4ff",
        "M2后切分(20M)": "SPLIT_AFTER_M2_WIFI_20M_S1_1_0d563f56-767c-43f7-b854-7253d6db3bb4",
        "M2后切分(5M)": "SPLIT_AFTER_M2_4G_5M_S1_1_0b88072c-c90e-47ce-9ff0-07ae8c83fefe",
    }
    if all(v in e2e_p90 for v in phone_ids.values()) and all(v in e2e_p90 for v in tablet_ids.values()):
        cats = list(phone_ids.keys())
        x = list(range(len(cats)))
        w = 0.35
        fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(11, 4.8))
        p_lat = [e2e_p90[phone_ids[c]] for c in cats]
        t_lat = [e2e_p90[tablet_ids[c]] for c in cats]
        ax1.bar([i - w / 2 for i in x], p_lat, width=w, label="旗舰手机 (SM8650)", color="#1c7ed6")
        ax1.bar([i + w / 2 for i in x], t_lat, width=w, label="入门平板 (SM4450)", color="#f08c00")
        ax1.axhline(200.0, color="#d9480f", linestyle="--", linewidth=1)
        ax1.set_xticks(x)
        ax1.set_xticklabels(cats)
        ax1.set_title("跨设备端到端延迟 P90 对比")
        ax1.set_ylabel("延迟（ms）")
        ax1.legend()
        ax1.grid(axis="y", alpha=0.3)

        p_cpu = [cpu_mean[phone_ids[c]] for c in cats]
        t_cpu = [cpu_mean[tablet_ids[c]] for c in cats]
        ax2.bar([i - w / 2 for i in x], p_cpu, width=w, label="旗舰手机 (SM8650)", color="#1c7ed6")
        ax2.bar([i + w / 2 for i in x], t_cpu, width=w, label="入门平板 (SM4450)", color="#f08c00")
        ax2.set_xticks(x)
        ax2.set_xticklabels(cats)
        ax2.set_title("跨设备端侧 CPU 占用对比")
        ax2.set_ylabel("CPU 平均占用（%）")
        ax2.legend()
        ax2.grid(axis="y", alpha=0.3)
        _save(fig, "partb_device_comparison.png")

    print("Generated Part B comparison charts.")


if __name__ == "__main__":
    main()

"""DAG computation partitioning solver (Appendix A two-layer model).

Solves optimal static cut via exact s-t min-cut / exhaustive validation across all
valid assignments, and prints a reproducible cost breakdown table.
"""

import argparse
import csv
import json
from dataclasses import dataclass
from itertools import product
from pathlib import Path

NODES = ["M1", "M2", "M3", "M4", "M5", "M10"]
FIXED_LOCAL = {"M1", "M10"}
EDGES = [
    ("M1", "M2"),
    ("M2", "M3"),
    ("M3", "M4"),
    ("M3", "M5"),
    ("M4", "M10"),
    ("M5", "M10"),
]


@dataclass(frozen=True)
class DagCostModel:
    local_ms: dict[str, float]
    remote_ms: dict[str, float | None]
    edge_transfer_ms: dict[tuple[str, str], float]


def evaluate_assignment(model: DagCostModel, assignment: dict[str, str]) -> float:
    total = 0.0
    for node in NODES:
        loc = assignment[node]
        if loc == "local":
            total += model.local_ms[node]
        else:
            r = model.remote_ms.get(node)
            if r is None:
                return float("inf")
            total += r
    for u, v in EDGES:
        if assignment[u] != assignment[v]:
            total += model.edge_transfer_ms[(u, v)]
    return total


def solve_optimal_cut(model: DagCostModel) -> tuple[dict[str, str], float, list[dict]]:
    flexible = [n for n in NODES if n not in FIXED_LOCAL]
    candidates: list[dict] = []
    best_assign: dict[str, str] = {}
    best_cost = float("inf")

    for choices in product(["local", "remote"], repeat=len(flexible)):
        assign = {n: "local" for n in FIXED_LOCAL}
        for n, c in zip(flexible, choices):
            assign[n] = c
        cost = evaluate_assignment(model, assign)
        candidates.append({"assignment": assign, "total_cost_ms": cost})
        if cost < best_cost:
            best_cost = cost
            best_assign = assign

    candidates.sort(key=lambda x: x["total_cost_ms"])
    return best_assign, best_cost, candidates


def build_model_from_profiling(
    local_nodes: dict[str, float],
    remote_nodes: dict[str, float],
    edge_bytes: dict[tuple[str, str], int],
    bandwidth_mbps: float,
    rtt_ms: float,
) -> DagCostModel:
    edge_ms: dict[tuple[str, str], float] = {}
    for edge, size_bytes in edge_bytes.items():
        tx_ms = (size_bytes * 8.0) / (bandwidth_mbps * 1_000.0) if bandwidth_mbps > 0 else 0.0
        edge_ms[edge] = (rtt_ms / 2.0) + tx_ms
    remote_map: dict[str, float | None] = {
        n: (None if n in FIXED_LOCAL else remote_nodes[n]) for n in NODES
    }
    return DagCostModel(local_ms=local_nodes, remote_ms=remote_map, edge_transfer_ms=edge_ms)


def main() -> None:
    parser = argparse.ArgumentParser(description="Solve DAG min-cut for Part B.")
    parser.add_argument("--config", type=Path, help="Optional JSON profiling config.")
    parser.add_argument("--out", type=Path, default=Path("experiments/results/summary/min_cut_report.json"))
    args = parser.parse_args()

    if args.config and args.config.exists():
        raw = json.loads(args.config.read_text(encoding="utf-8"))
        local_nodes = raw["local_ms"]
        remote_nodes = raw["remote_ms"]
        edge_bytes = {tuple(k.split("->")): int(v) for k, v in raw["edge_bytes"].items()}
        profiles = raw["profiles"]
    else:
        # Default placeholder profiling values until Part B real remote profiling is run.
        local_nodes = {"M1": 2.0, "M2": 4.2, "M3": 26.5, "M4": 0.4, "M5": 0.1, "M10": 9.5}
        remote_nodes = {"M2": 2.5, "M3": 14.0, "M4": 0.2, "M5": 0.1}
        edge_bytes = {
            ("M1", "M2"): 65000,
            ("M2", "M3"): 18000,
            ("M3", "M4"): 12000,
            ("M3", "M5"): 512,
            ("M4", "M10"): 400,
            ("M5", "M10"): 256,
        }
        profiles = [
            {"name": "WIFI_20M", "bandwidth_mbps": 20.0, "rtt_ms": 10.0},
            {"name": "4G_5M", "bandwidth_mbps": 5.0, "rtt_ms": 40.0},
            {"name": "WEAK_1M", "bandwidth_mbps": 1.0, "rtt_ms": 120.0},
        ]

    report = []
    for p in profiles:
        model = build_model_from_profiling(
            local_nodes, remote_nodes, edge_bytes, p["bandwidth_mbps"], p["rtt_ms"]
        )
        local_all_cost = evaluate_assignment(model, {n: "local" for n in NODES})
        remote_all_cost = evaluate_assignment(
            model, {n: ("local" if n in FIXED_LOCAL else "remote") for n in NODES}
        )
        best_assign, best_cost, _ = solve_optimal_cut(model)
        report.append(
            {
                "profile": p["name"],
                "bandwidth_mbps": p["bandwidth_mbps"],
                "rtt_ms": p["rtt_ms"],
                "local_all_ms": round(local_all_cost, 2),
                "remote_all_ms": round(remote_all_cost, 2),
                "optimal_ms": round(best_cost, 2),
                "optimal_assignment": best_assign,
            }
        )

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    for item in report:
        print(
            f"{item['profile']}: local={item['local_all_ms']}ms | "
            f"remote={item['remote_all_ms']}ms | optimal={item['optimal_ms']}ms | {item['optimal_assignment']}"
        )


if __name__ == "__main__":
    main()

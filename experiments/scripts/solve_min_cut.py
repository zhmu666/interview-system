"""DAG computation partitioning solver (Appendix A two-layer model).

Solves optimal static cut via exact s-t min-cut / exhaustive validation across all
valid assignments, and prints a reproducible cost breakdown table.
"""

import argparse
import math
from collections import deque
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


def minimum_cut(model: DagCostModel) -> tuple[dict[str, str], float]:
    """Edmonds–Karp. The source side runs locally. Pin M1 and M10 by contraction."""
    source, sink = "local", "remote"
    residual = {v: {} for v in [source, sink, *NODES]}

    def arc(u, v, capacity):
        if not math.isfinite(capacity) or capacity < 0:
            raise ValueError("Costs must be finite and non-negative")
        residual[u][v] = residual[u].get(v, 0.0) + capacity
        residual[v].setdefault(u, 0.0)

    pinned = FIXED_LOCAL | {n for n in NODES if model.remote_ms.get(n) is None}
    for n in NODES:
        if n in pinned:
            arc(source, sink, model.local_ms[n])
        else:
            arc(source, n, model.remote_ms[n])
            arc(n, sink, model.local_ms[n])
    for edge in EDGES:
        u, v = (source if n in pinned else n for n in edge)
        if u != v:
            for a, b in [(u, v), (v, u)]:
                arc(a, b, model.edge_transfer_ms[edge])

    flow = 0.0
    while True:
        parent = {source: None}
        queue = deque([source])
        while queue and sink not in parent:
            u = queue.popleft()
            for v, capacity in residual[u].items():
                if capacity > 0 and v not in parent:
                    parent[v] = u
                    queue.append(v)
        if sink not in parent:
            return {n: source if n in pinned or n in parent else sink for n in NODES}, flow
        path = []
        v = sink
        while v != source:
            path.append((parent[v], v))
            v = parent[v]
        delta = min(residual[u][v] for u, v in path)
        flow += delta
        for u, v in path:
            residual[u][v] -= delta
            residual[v][u] += delta


def solve_optimal_cut(model: DagCostModel) -> tuple[dict[str, str], float, list[dict]]:
    flexible = [n for n in NODES if n not in FIXED_LOCAL]
    candidates: list[dict] = []
    best_assign, best_cost = minimum_cut(model)

    for choices in product(["local", "remote"], repeat=len(flexible)):
        assign = {n: "local" for n in FIXED_LOCAL}
        for n, c in zip(flexible, choices):
            assign[n] = c
        cost = evaluate_assignment(model, assign)
        candidates.append({"assignment": assign, "total_cost_ms": cost})

    candidates.sort(key=lambda x: x["total_cost_ms"])
    for check in (candidates[0]["total_cost_ms"], evaluate_assignment(model, best_assign)):
        if not math.isclose(check, best_cost, abs_tol=1e-8):
            raise ArithmeticError("Min-cut and independent assignment costs disagree")
    return best_assign, best_cost, candidates


def build_model_from_profiling(
    local_nodes: dict[str, float],
    remote_nodes: dict[str, float],
    edge_bytes: dict[tuple[str, str], int],
    bandwidth_mbps: float,
    rtt_ms: float,
) -> DagCostModel:
    if bandwidth_mbps <= 0 or not math.isfinite(bandwidth_mbps) or not math.isfinite(rtt_ms) or rtt_ms < 0:
        raise ValueError("Expected positive bandwidth and nonnegative RTT")
    edge_ms: dict[tuple[str, str], float] = {}
    for edge, size_bytes in edge_bytes.items():
        if size_bytes < 0 or not math.isfinite(size_bytes):
            raise ValueError("Expected a nonnegative edge size")
        tx_ms = (size_bytes * 8.0) / (bandwidth_mbps * 1_000.0)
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

    config = args.config or Path(__file__).resolve().parents[1] / "results/summary/partb_profiling.json"
    raw = json.loads(config.read_text(encoding="utf-8"))
    local_nodes = raw["local_ms"]
    remote_nodes = raw["remote_ms"]
    edge_bytes = {tuple(k.split("->")): int(v) for k, v in raw["edge_bytes"].items()}
    profiles = raw["profiles"]

    report = []
    for p in profiles:
        model = build_model_from_profiling(
            local_nodes, remote_nodes, edge_bytes, p["bandwidth_mbps"], p["rtt_ms"]
        )
        local_all_cost = evaluate_assignment(model, {n: "local" for n in NODES})
        remote_all_cost = evaluate_assignment(
            model, {n: ("local" if n in FIXED_LOCAL else "remote") for n in NODES}
        )
        best_assign, best_cost, candidates = solve_optimal_cut(model)
        report.append(
            {
                "profile": p["name"],
                "bandwidth_mbps": p["bandwidth_mbps"],
                "rtt_ms": p["rtt_ms"],
                "local_all_ms": round(local_all_cost, 2),
                "remote_all_ms": round(remote_all_cost, 2),
                "optimal_ms": round(best_cost, 2),
                "optimal_assignment": best_assign,
                "verification_count": len(candidates),
                "edge_cost_ms": {"->".join(e): round(v, 5) for e, v in model.edge_transfer_ms.items()},
                "split_m2_ms": round(evaluate_assignment(model, {n: "remote" if n in {"M3","M4","M5"} else "local" for n in NODES}), 2),
                "split_m3_ms": round(evaluate_assignment(model, {n: "remote" if n in {"M4","M5"} else "local" for n in NODES}), 2),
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

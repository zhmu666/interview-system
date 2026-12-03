import csv
import json
import tempfile
import unittest
from pathlib import Path

from analyze_results import analyze, stats
from solve_min_cut import build_model_from_profiling, evaluate_assignment, solve_optimal_cut


class AnalysisTest(unittest.TestCase):
    def test_percentiles(self):
        result = stats([1, 2, 3, 4, 5])
        self.assertEqual(result["p50"], 3)
        self.assertAlmostEqual(result["p90"], 4.6)
        self.assertAlmostEqual(result["std"], 2**0.5)

    def test_aborted_not_reported(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            (root / "run_metadata.json").write_text(
                json.dumps({"complete": False}), encoding="utf-8"
            )
            self.assertEqual(analyze(root, root / "out"), [])
            self.assertFalse((root / "out/latency_summary.csv").exists())

    def test_completed_run_includes_e2e_render_ms(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            run_dir = root / "S1_1_demo"
            run_dir.mkdir()
            (run_dir / "run_metadata.json").write_text(
                json.dumps(
                    {
                        "run_id": "S1_1_demo",
                        "scenario": "S1",
                        "repeat": 1,
                        "complete": True,
                        "measurement_duration_s": 60,
                    }
                ),
                encoding="utf-8",
            )
            with (run_dir / "vision_frames.csv").open(
                "w", newline="", encoding="utf-8"
            ) as f:
                writer = csv.writer(f)
                writer.writerow(
                    [
                        "run_id",
                        "scenario",
                        "repeat",
                        "result_elapsed_ns",
                        "camera_timestamp_ns",
                        "image_conversion_ms",
                        "mediapipe_inference_ms",
                        "m4_postprocess_ms",
                        "m5_postprocess_ms",
                        "total_processing_ms",
                        "analyzer_receive_to_result_ms",
                        "e2e_render_ms",
                        "face_detected",
                        "failed",
                        "frame_width",
                        "frame_height",
                        "result_interval_ms",
                    ]
                )
                writer.writerow(
                    [
                        "S1_1_demo",
                        "S1",
                        "1",
                        "1000",
                        "900",
                        "5.0",
                        "20.0",
                        "0.2",
                        "0.1",
                        "26.0",
                        "26.0",
                        "38.0",
                        "true",
                        "false",
                        "640",
                        "480",
                        "",
                    ]
                )

            out = root / "out"
            throughput = analyze(root, out)
            self.assertEqual(len(throughput), 1)
            with (out / "latency_summary.csv").open(encoding="utf-8-sig") as f:
                summary_rows = list(csv.DictReader(f))
            metrics = {row["metric"]: float(row["p50"]) for row in summary_rows}
            self.assertEqual(metrics["e2e_render_ms"], 38.0)

    def test_min_cut_solver_selects_lower_cost_cut(self):
        local_ms = {"M1": 2.0, "M2": 4.0, "M3": 40.0, "M4": 1.0, "M5": 1.0, "M10": 5.0}
        remote_ms = {"M2": 3.0, "M3": 10.0, "M4": 0.5, "M5": 0.5}
        edge_bytes = {
            ("M1", "M2"): 60000,
            ("M2", "M3"): 15000,
            ("M3", "M4"): 10000,
            ("M3", "M5"): 500,
            ("M4", "M10"): 400,
            ("M5", "M10"): 200,
        }
        model = build_model_from_profiling(local_ms, remote_ms, edge_bytes, 20.0, 10.0)
        local_cost = evaluate_assignment(model, {n: "local" for n in local_ms})
        best_assign, best_cost, _ = solve_optimal_cut(model)
        self.assertLess(best_cost, local_cost)
        self.assertEqual(best_assign["M3"], "remote")


if __name__ == "__main__":
    unittest.main()

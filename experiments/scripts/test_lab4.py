import unittest
import random
from solve_min_cut import EDGES, NODES, FIXED_LOCAL, build_model_from_profiling, solve_optimal_cut
from pathlib import Path
from tempfile import TemporaryDirectory
import json
from analyze_results import analyze


class Lab4Test(unittest.TestCase):
    def test_random_networks(self):
        rng = random.Random(20261214)
        for _ in range(100):
            model = build_model_from_profiling(
                {v: rng.random()*80 for v in NODES},
                {v: rng.random()*40 for v in NODES},
                {e: rng.randint(0, 10000) for e in EDGES}, 10, rng.random()*15)
            best, cost, checks = solve_optimal_cut(model)
            self.assertEqual(len(checks), 16)
            self.assertTrue(all(best[v] == "local" for v in FIXED_LOCAL))
            self.assertAlmostEqual(cost, checks[0]["total_cost_ms"])

    def test_no_bandwidth_is_not_free(self):
        with self.assertRaises(ValueError):
            build_model_from_profiling({}, {}, {}, 0, 30)

    def test_mixed_run_is_dynamic(self):
        with TemporaryDirectory() as temp:
            root = Path(temp)
            (root/"run_metadata.json").write_text(json.dumps(dict(run_id="A", scenario="S1",
                repeat=1, complete=True, model="V2307A", measurement_duration_s=60)))
            (root/"vision_frames.csv").write_text("run_id,partition_mode,failed\nA,LOCAL_ALL,false\nA,SPLIT_AFTER_M2,false\n")
            row, = analyze(root, root/"summary")
            self.assertEqual(row["kind"], "dynamic")
            self.assertEqual(row["device"], "V2307A")


    def test_missing_input_preserves_existing_summary(self):
        with TemporaryDirectory() as temp:
            root = Path(temp)
            previous = root / "latency_summary.csv"
            previous.write_text("keep")
            with self.assertRaises(FileNotFoundError):
                analyze(root / "missing", root)
            self.assertEqual(previous.read_text(), "keep")

    def test_duplicate_runs_and_resource_mismatch(self):
        with TemporaryDirectory() as temp:
            root = Path(temp)
            for name in ("first", "second"):
                folder = root / name
                folder.mkdir()
                (folder / "run_metadata.json").write_text(json.dumps(dict(
                    run_id="A", scenario="S1", repeat=1, complete=True, measurement_duration_s=60)))
                (folder / "vision_frames.csv").write_text("run_id,failed\nA,false\n")
            with self.assertRaisesRegex(ValueError, "Duplicate"):
                analyze(root, root / "out")
            (root / "first/adb_resources.csv").write_text("run_id,cpu_percent\nB,25\n")
            with self.assertRaisesRegex(ValueError, "Mismatched"):
                analyze(root, root / "out")

    def test_invalid_network_measurements(self):
        with self.assertRaises(ValueError):
            build_model_from_profiling({}, {}, {}, 10, float("nan"))
        with self.assertRaises(ValueError):
            build_model_from_profiling({}, {}, {("M1", "M2"): -10}, 10, 5)

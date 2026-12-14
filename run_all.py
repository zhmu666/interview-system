"""Reproduce tests and archive summaries without changing the published data."""
import argparse
import csv
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parent
PYTHON = sys.executable


def run(folder, *args):
    print(">", *args, flush=True)
    subprocess.run(args, cwd=folder, check=True,
                   env={**os.environ, "PYTHONDONTWRITEBYTECODE": "1", "PYTHONUTF8": "1",
                        "PYTHONOPTIMIZE": "0"})


def load_result(path):
    with path.open(encoding="utf-8-sig", newline="") as file:
        return json.load(file) if path.suffix == ".json" else list(csv.reader(file))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--charts", action="store_true", help="also regenerate charts in a temporary copy")
    parser.add_argument("--android", action="store_true", help="build and test Android in a temporary copy")
    args = parser.parse_args()
    if not __debug__:
        raise SystemExit("Run without Python -O")
    run(ROOT, PYTHON, "-m", "pip", "check")
    run(ROOT / "server", PYTHON, "-m", "pytest", "-v", "-p", "no:cacheprovider")
    run(ROOT / "server", PYTHON, "tests/loopback.py")
    run(ROOT, PYTHON, "-m", "unittest", "discover", "-s", "experiments/scripts", "-p", "test_*.py", "-v")
    with tempfile.TemporaryDirectory(prefix="lab4-") as work:
        tmp = Path(work)
        ignore = shutil.ignore_patterns("__pycache__", ".gradle", "build", "local.properties", "new",
                                        "new_summary", "charts", ".idea", ".gradle-download")
        shutil.copytree(ROOT / "experiments", tmp / "experiments", ignore=ignore)
        android = Path("android") if args.android else Path("android/app/src/main/assets")
        shutil.copytree(ROOT / android, tmp / android, ignore=ignore)
        summary = Path("experiments/results/summary")
        checks = ("latency_summary.csv", "resource_summary.csv", "throughput_summary.csv",
                  "min_cut_report.json", "archive_runs.csv", "archive_switches.csv", "resource_tradeoff.csv")
        for name in checks:
            (tmp / summary / name).unlink()
        for script in ("analyze_results", "solve_min_cut", "verify_archive", "resource_tradeoff"):
            run(tmp, PYTHON, f"experiments/scripts/{script}.py")
        for name in checks:
            if load_result(tmp / summary / name) != load_result(ROOT / summary / name):
                raise RuntimeError(f"Reproduction differs in {name}")
        print("PASS: all seven summaries match the published data", flush=True)
        if args.charts:
            (tmp / "docs/report-assets").mkdir(parents=True)
            dynamic, = (tmp / "experiments/results/raw").glob("SPLIT*e648*")
            for script in ("generate_charts", "generate_partb_charts", "generate_partc_timeline", "architecture"):
                extra = [str(dynamic)] if script == "generate_partc_timeline" else []
                run(tmp, PYTHON, f"experiments/scripts/{script}.py", *extra)
            for image in (ROOT / "docs/report-assets").glob("*.png"):
                if not (tmp / "docs/report-assets" / image.name).is_file():
                    raise RuntimeError(f"Missing regenerated chart: {image.name}")
        if args.android:
            wrapper = str(tmp / "android/gradlew.bat") if os.name == "nt" else "sh"
            extra = [] if os.name == "nt" else ["gradlew"]
            run(tmp / "android", wrapper, *extra, ":app:testDebugUnitTest", ":app:assembleDebug",
                "--console=plain", "--max-workers=4")
    print("PASS: requested checks completed")


if __name__ == "__main__":
    main()

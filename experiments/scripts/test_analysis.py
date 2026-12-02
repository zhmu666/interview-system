import unittest,tempfile,json,csv
from pathlib import Path
from analyze_results import stats,analyze
class AnalysisTest(unittest.TestCase):
 def test_percentiles(self):
  s=stats([1,2,3,4,5]);self.assertEqual(s['p50'],3);self.assertAlmostEqual(s['p90'],4.6);self.assertAlmostEqual(s['std'],2**.5)
 def test_aborted_not_reported(self):
  with tempfile.TemporaryDirectory() as d:
   root=Path(d);(root/'run_metadata.json').write_text(json.dumps({'complete':False}));self.assertEqual(analyze(root,root/'out'),[]);self.assertFalse((root/'out/latency_summary.csv').exists())
if __name__=='__main__':unittest.main()

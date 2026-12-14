"""Teste pentru inspect_dxf.py. Rulare: tools\\.venv\\Scripts\\python.exe -m unittest discover -s tools -v"""
import sys
import tempfile
import unittest
from pathlib import Path

import ezdxf
import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import inspect_dxf as ins  # noqa: E402


def make_sample(path: Path) -> None:
    doc = ezdxf.new("R2010")
    doc.header["$INSUNITS"] = 6
    usa = doc.blocks.new("USA_90")
    usa.add_line((0, 0), (0.9, 0))
    usa.add_arc((0, 0), 0.9, 0, 90)
    msp = doc.modelspace()
    for a, b in [((0, 0), (10, 0)), ((10, 0), (10, 8)), ((10, 8), (0, 8))]:
        msp.add_line(a, b, dxfattribs={"layer": "PERETI"})
    msp.add_lwpolyline([(0, 8), (0, 0)], dxfattribs={"layer": "PERETI"})
    for x in (2, 5, 8):
        msp.add_blockref("USA_90", (x, 0), dxfattribs={"layer": "USI"})
    msp.add_text("PLAN PARTER", dxfattribs={"layer": "TEXT", "insert": (0, -2)})
    msp.add_text("Birou 1", dxfattribs={"layer": "TEXT"})
    msp.add_mtext("Casa scării", dxfattribs={"layer": "TEXT"})
    msp.add_text("S=12,50 mp", dxfattribs={"layer": "TEXT"})
    msp.add_text("xyz123", dxfattribs={"layer": "TEXT"})
    doc.saveas(path)


class InspectDxfTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        self.dxf = self.dir / "sample.dxf"
        make_sample(self.dxf)

    def tearDown(self):
        self.tmp.cleanup()

    def test_layers_blocks_and_texts(self):
        rep = ins.inspect_file(self.dxf, self.dir / "previews")
        self.assertEqual(rep.units, "m")
        self.assertEqual(rep.layer_types["PERETI"]["LINE"], 3)
        self.assertEqual(rep.layer_types["PERETI"]["LWPOLYLINE"], 1)
        self.assertEqual(rep.layer_types["USI"]["INSERT"], 3)
        self.assertEqual(rep.blocks["USA_90"], 3)
        self.assertIn("PLAN PARTER", rep.floor_texts)
        self.assertEqual(set(rep.room_texts), {"Birou 1", "Casa scării"})
        self.assertEqual(rep.area_labels, 1)
        self.assertTrue(rep.preview and rep.preview.exists())

    def test_categorize(self):
        self.assertIn("pereți", ins.categorize("A-PERETI"))
        self.assertIn("uși", ins.categorize("USI"))
        self.assertIn("hidranți", ins.categorize("HI-Hidranti"))
        self.assertIn("sprinklere", ins.categorize("SPRINKLERE_cap"))
        self.assertEqual(ins.categorize("Hatch"), [])

    def test_insert_transform_matches_ezdxf(self):
        doc = ezdxf.readfile(self.dxf)
        ref = doc.modelspace().add_blockref("USA_90", (3, 4), dxfattribs={"rotation": 30, "xscale": 2, "yscale": 2})
        segs = ins.SegmentCollector(doc).insert_segments(ref)
        line = next(e for e in ref.virtual_entities() if e.dxftype() == "LINE")
        expected = [[line.dxf.start.x, line.dxf.start.y], [line.dxf.end.x, line.dxf.end.y]]
        self.assertTrue(np.allclose(segs[0], expected))

    def test_scale_text_is_not_a_room(self):
        self.assertIsNone(ins.classify_text("Scara: 1/200"))
        self.assertIsNone(ins.classify_text("SCARA 1/500"))
        self.assertEqual(ins.classify_text("CASA SCARII"), "room")

    def test_far_apart_plans_become_separate_zones(self):
        def square(x, y, n=200):
            t = np.linspace(0, 10, n)
            pts = np.concatenate([np.c_[x + t, y + 0 * t], np.c_[x + 10 + 0 * t, y + t], np.c_[x + t, y + 10 + 0 * t]])
            return ins.polyline_to_segments(pts)

        stray = np.array([[[1e6, 1e6], [1e6 + 1, 1e6]]])  # obiect rătăcit departe
        segs = np.concatenate([square(0, 0), square(5000, 0), stray])
        zones = ins.plan_clusters(segs)
        self.assertEqual(len(zones), 2)
        for lo, hi, _ in zones:
            self.assertLess((hi - lo).max(), 20)

    def test_strip_of_sheets_is_split_and_degenerate_zone_is_safe(self):
        def frame(x):  # chenar de planșă din 4 linii lungi, fără nimic înăuntru
            return ins.polyline_to_segments(np.array([[x, 0], [x + 10, 0], [x + 10, 8], [x, 8], [x, 0]], dtype=float))

        segs = np.concatenate([frame(0), frame(12), frame(24), frame(36)])  # 4 planșe aproape lipite
        pts = segs.reshape(-1, 2)
        parts = ins.split_strip(segs, pts.min(axis=0), pts.max(axis=0))
        self.assertEqual(len(parts), 4)
        for lo, hi, _ in parts:
            self.assertTrue(np.allclose(hi - lo, [10, 8]))  # fiecare planșă întreagă
        line = np.array([[[5.0, 0.0], [5.0, 3.0]]])  # lățime zero pe o axă
        self.assertEqual(len(ins.split_strip(line, np.array([5.0, 0.0]), np.array([5.0, 3.0]))), 1)
        dot = np.array([[[1e5, 2.0], [1e5, 2.0]]])  # zonă de mărime zero (cazul din Netzsin)
        self.assertEqual(len(ins.split_strip(dot, dot[0, 0], dot[0, 1])), 1)

    def test_main_writes_report(self):
        report = self.dir / "docs" / "r.md"
        code = ins.main([str(self.dxf), "--report", str(report), "--previews", str(self.dir / "p")])
        self.assertEqual(code, 0)
        text = report.read_text(encoding="utf-8")
        self.assertIn("## sample.dxf", text)
        self.assertIn("USA_90", text)
        self.assertIn("](../p/sample.png)", text)  # link relativ, nu absolut


if __name__ == "__main__":
    unittest.main()

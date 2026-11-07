"""Teste pentru dxf_to_floor.py pe un DXF sintetic care imită capcanele din SARMIS.

Rulare: tools\\.venv\\Scripts\\python.exe -m unittest discover -s tools -v
"""
import json
import math
import sys
import tempfile
import unittest
from pathlib import Path

import ezdxf
import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import dxf_to_floor as d2f  # noqa: E402

SCALE = 2.0          # desenul e la jumătate: 1 unitate = 2 m
OX, OY = 5000.0, 3000.0  # planșa e departe de origine (ca în coordonatele Stereo70)
U = 1 / SCALE         # 1 m în unități de desen


def P(x, y):
    """Coordonate reale (m, relativ la colțul clădirii) -> coordonate desen."""
    return (OX + x * U, OY + y * U)


def offset_block(doc, name, shape):
    """Bloc cu geometria definită direct în coordonatele planului și punct de bază (0,0),
    inserat cu o translație inversă — exact cum sunt simbolurile din SARMIS."""
    blk = doc.blocks.new(name)
    shape(blk)
    return blk


def build(path: Path) -> None:
    doc = ezdxf.new("R2010")
    doc.header["$INSUNITS"] = 1  # „inch” — greșit intenționat, ca în SARMIS
    msp = doc.modelspace()
    W = {"layer": "00PERETI"}

    # clădire 10 × 6 m, pereți dubli de 0,25 m
    for (x0, y0, x1, y1) in [(0, 0, 10, 0), (10, 0, 10, 6), (10, 6, 0, 6), (0, 6, 0, 0)]:
        msp.add_line(P(x0, y0), P(x1, y1), dxfattribs=W)
    for (x0, y0, x1, y1) in [(0.25, 0.25, 9.75, 0.25), (9.75, 0.25, 9.75, 5.75), (9.75, 5.75, 0.25, 5.75), (0.25, 5.75, 0.25, 0.25)]:
        msp.add_line(P(x0, y0), P(x1, y1), dxfattribs=W)
    # perete interior x=5 (dublu), cu hașură explodată la 45° și o linie de mobilier
    msp.add_line(P(5, 0.25), P(5, 5.75), dxfattribs=W)
    msp.add_line(P(5.2, 0.25), P(5.2, 5.75), dxfattribs=W)
    for k in range(10):
        msp.add_line(P(5, 0.5 + 0.5 * k), P(5.2, 0.7 + 0.5 * k), dxfattribs=W)
    msp.add_line(P(1.5, 3.0), P(3.5, 3.0), dxfattribs=W)  # masă: linie fără pereche

    # ușă de 0,9 m: balama în (5.2, 2), închisă spre (5.2, 2.9), foaia deschisă spre (6.1, 2)
    msp.add_arc(P(5.2, 2.0), 0.9 * U, 0, 90, dxfattribs=W)
    msp.add_line(P(5.2, 2.0), P(6.1, 2.0), dxfattribs=W)

    # scară: 5 trepte de 0,30 m, linii verticale de 1,0 m
    for k in range(6):
        msp.add_line(P(7 + 0.3 * k, 1), P(7 + 0.3 * k, 2), dxfattribs=W)
    msp.add_text("5 T. @ 0.300 m", dxfattribs={**W, "insert": P(7.4, 1.5), "height": 0.05})
    msp.add_text("6 R. @ 0.170 m", dxfattribs={**W, "insert": P(7.4, 1.6), "height": 0.05})

    # simboluri cu geometria la coordonatele planului, inserate cu offset invers
    offset_block(doc, "Exit", lambda b: b.add_lwpolyline([P(9.4, 5.2), P(9.6, 5.2), P(9.6, 5.3), P(9.4, 5.3)], close=True))
    offset_block(doc, "Hidrant int", lambda b: b.add_circle(P(1, 1), 0.2 * U))
    offset_block(doc, "Stingător", lambda b: b.add_lwpolyline([P(1.8, 1), P(2.2, 1), P(2, 1.4), P(1.8, 1)]))
    # săgeată spre +y: vârf (3, 4.4), bază la y=4.0
    offset_block(doc, "Sageata evacuare", lambda b: b.add_lwpolyline([P(2.9, 4.0), P(3.1, 4.0), P(3.0, 4.4), P(2.9, 4.0)]))
    for name in ("Exit", "Hidrant int", "Stingător", "Sageata evacuare"):
        msp.add_blockref(name, (0, 0), dxfattribs={"layer": "0"})
        msp.add_blockref(name, (40 * U, 0), dxfattribs={"layer": "0"})  # copie pe cealaltă planșă -> ignorată

    # chenarul planșei (dublu, tot pe 00PERETI, ca în SARMIS) — nu e perete
    for m in (0.0, 0.1):
        x0, y0, x1, y1 = -3 + m, -3 + m, 16 - m, 10 - m
        for a, b in [((x0, y0), (x1, y0)), ((x1, y0), (x1, y1)), ((x1, y1), (x0, y1)), ((x0, y1), (x0, y0))]:
            msp.add_line(P(*a), P(*b), dxfattribs=W)
    msp.add_text("PLAN TEST", dxfattribs={"layer": "0", "insert": P(4, 8.5), "height": 0.2})
    msp.add_text("CAMERA", dxfattribs={**W, "insert": P(2.5, 4.5), "height": 0.1})
    msp.add_mtext("2.HOL", dxfattribs={**W, "insert": P(7.5, 4.5), "char_height": 0.1})
    msp.add_text("Scara: 1/50", dxfattribs={**W, "insert": P(8, 0.5), "height": 0.05})
    # layer cu nume de persoană (ca în planul cadastral): NU trebuie să apară nimic din el
    msp.add_text("CAMERA POPESCU", dxfattribs={"layer": "POPESCU ION", "insert": P(3, 2), "height": 0.1})
    msp.add_line(P(1, 0.5), P(4, 0.5), dxfattribs={"layer": "POPESCU ION"})
    msp.add_line(P(1, 0.7), P(4, 0.7), dxfattribs={"layer": "POPESCU ION"})

    # a doua planșă, la 40 m distanță, cu alt titlu și propriile camere -> exclusă
    for (x0, y0, x1, y1) in [(37, -3, 56, -3), (56, -3, 56, 10), (56, 10, 37, 10), (37, 10, 37, -3), (40, 0, 50, 0), (40, 0.25, 50, 0.25)]:
        msp.add_line(P(x0, y0), P(x1, y1), dxfattribs=W)
    msp.add_text("PLAN ALTUL", dxfattribs={"layer": "0", "insert": P(44, 8.5), "height": 0.2})
    msp.add_text("BIROU", dxfattribs={**W, "insert": P(44, 3), "height": 0.1})
    doc.saveas(path)


class DxfToFloorTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.dir = Path(cls.tmp.name)
        cls.dxf = cls.dir / "test.dxf"
        build(cls.dxf)
        code = d2f.main([str(cls.dxf), "--floor", "parter", "0", "^PLAN TEST$", "--out", str(cls.dir), "--name", "t"])
        assert code == 0
        cls.data = json.loads((cls.dir / "t" / "parter" / "floor.json").read_text(encoding="utf-8"))

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def test_scale_from_stair_note_not_header(self):
        self.assertAlmostEqual(self.data["scale"]["factor"], SCALE, places=2)
        self.assertEqual(self.data["units"], "m")

    def test_origin_bottom_left_and_size_in_meters(self):
        pts = np.array(self.data["walls"]).reshape(-1, 2)
        self.assertAlmostEqual(pts.min(), 0.0, places=3)
        self.assertAlmostEqual(self.data["size_m"][0], 10.0, places=1)
        self.assertAlmostEqual(self.data["size_m"][1], 6.0, places=1)

    def test_walls_drop_hatch_and_furniture(self):
        segs = np.array(self.data["walls"]).reshape(-1, 2, 2)
        d = segs[:, 1] - segs[:, 0]
        ang = np.degrees(np.arctan2(d[:, 1], d[:, 0])) % 180
        self.assertFalse(np.any(np.abs(ang - 45) < 2), "hașura la 45° nu e perete")
        self.assertLessEqual(np.ptp(segs[..., 0]), 10.01, "chenarul planșei nu e perete")
        table = [s for s in segs if np.allclose(s[:, 1], 3.0) and np.allclose(sorted(s[:, 0]), [1.5, 3.5])]
        self.assertEqual(table, [], "linia de masă fără pereche nu e perete")
        self.assertGreaterEqual(len(segs), 10)

    def test_door_width_and_closed_side(self):
        self.assertEqual(len(self.data["doors"]), 1)
        door = self.data["doors"][0]
        self.assertAlmostEqual(door["width_m"], 0.9, places=2)
        np.testing.assert_allclose(door["hinge"], [5.2, 2.0], atol=0.01)
        np.testing.assert_allclose(door["closed_end"], [5.2, 2.9], atol=0.01)
        self.assertTrue(door["leaf_found"])

    def test_stairs(self):
        self.assertEqual(len(self.data["stairs"]), 1)
        s = self.data["stairs"][0]
        self.assertEqual((s["treads"], s["risers"]), (5, 6))
        self.assertAlmostEqual(s["bbox"][2] - s["bbox"][0], 1.5, places=2)

    def test_symbols_use_real_geometry_position(self):
        for cat in ("exits", "hydrants", "extinguishers", "evacuation_arrows"):
            self.assertEqual(len(self.data[cat]), 1, cat)  # inserția deplasată e în afara clădirii
        np.testing.assert_allclose(self.data["exits"][0]["pos"], [9.5, 5.25], atol=0.01)
        np.testing.assert_allclose(self.data["hydrants"][0]["pos"], [1.0, 1.0], atol=0.01)
        np.testing.assert_allclose(self.data["evacuation_arrows"][0]["dir"], [0.0, 1.0], atol=0.01)

    def test_rooms_only_from_allowed_layers_and_this_sheet(self):
        self.assertEqual(sorted((r["type"], r["name"]) for r in self.data["rooms"]), [("CAMERA", "CAMERA"), ("HOL", "2.HOL")])
        blob = json.dumps(self.data, ensure_ascii=False)
        self.assertNotIn("POPESCU", blob)
        self.assertNotIn("BIROU", blob)  # e pe cealaltă planșă

    def test_png_written(self):
        self.assertTrue((self.dir / "t" / "parter" / "floor.png").stat().st_size > 10_000)

    def test_room_type_helper(self):
        self.assertEqual(d2f.room_type("11.SALA DE CONFERINTE 2"), "SALA")
        self.assertEqual(d2f.room_type("CASA SCARII"), "CASA SCARII")
        self.assertEqual(d2f.room_type("G.S.F."), "GRUP SANITAR")
        self.assertIsNone(d2f.room_type("Scara: 1/50"))
        self.assertIsNone(d2f.room_type("PLANSA:"))


if __name__ == "__main__":
    unittest.main()

"""Extrage etaje dintr-un plan DXF în floor.json (metri, origine în colțul stânga-jos) + PNG de verificare.

Utilizare (Windows, din rădăcina proiectului):
    tools\\.venv\\Scripts\\python.exe tools\\dxf_to_floor.py
    tools\\.venv\\Scripts\\python.exe tools\\dxf_to_floor.py --floor parter 0 "^PLAN PARTER$" --scale parter=2.46

Pași pentru fiecare etaj:
1. Planșa e găsită după titlu (text pe un layer permis) printre zonele dense ale desenului
   (aceeași grupare ca în inspect_dxf.py). Dacă titlul apare pe mai multe planșe, se alege
   cea cu cele mai multe simboluri de siguranță.
2. Scara reală se calculează din notele de scară „N T. @ x m” (lățimea treptei): pasul
   treptelor desenate vs. valoarea scrisă. Desenele din SARMIS sunt în „metri scalați”,
   cu altă scară pe fiecare planșă; antetul DXF ($INSUNITS = inch) e greșit.
3. Se citesc DOAR layerele din ALLOWED_LAYERS (pereți + layerul 0 pentru simboluri/texte),
   deci layerele cu nume de persoane din planul cadastral nu ajung niciodată în ieșire.
"""
from __future__ import annotations

import argparse
import json
import math
import re
import sys
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from pathlib import Path

import ezdxf
import numpy as np
from ezdxf import bbox

sys.path.insert(0, str(Path(__file__).resolve().parent))
import inspect_dxf as ins  # noqa: E402

import matplotlib  # noqa: E402

matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
from matplotlib.collections import LineCollection  # noqa: E402
from matplotlib.lines import Line2D  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_DXF = ROOT / "plans" / "Planuri Completate SARMIS 06.2025.dxf"
DEFAULT_FLOORS = [("parter", 0, r"^PLAN PARTER$"), ("etaj1", 1, r"^ETAJ 1$")]

WALL_LAYERS = re.compile(r"^(00PERETI|ZIDURI.*|Structural - Bearing.*)$")
ALLOWED_LAYERS = re.compile(WALL_LAYERS.pattern[:-2] + r"|0)$")  # + layerul 0 (simboluri, titluri)

BLOCKS = {
    "exits": re.compile(r"^Exit( \d+)?$", re.I),
    "evacuation_arrows": re.compile(r"^Sageata evacuare$", re.I),
    "hydrants": re.compile(r"^Hidrant int", re.I),
    "extinguishers": re.compile(r"^Sting[aă]tor$", re.I),
}
ROOM_TYPES = [  # (tip canonic, regex pe text normalizat) — ordinea contează
    ("CASA SCARII", r"casa scarii|scara\s*\+\s*lift"), ("CAMERA", r"camera"), ("BAIE", r"\bbaie"),
    ("HOL", r"\bhol\b"), ("VESTIBUL", r"vestibul"), ("CULOAR", r"culoar|coridor"), ("BIROU", r"birou"),
    ("RECEPTIE", r"receptie"), ("SALA", r"\bsala\b"), ("RESTAURANT", r"restaurant"), ("BAR", r"\bbar\b"),
    ("BUCATARIE", r"bucatarie"), ("OFICIU", r"oficiu"), ("DEPOZIT", r"depozit"), ("DEBARA", r"debara"),
    ("VESTIAR", r"vestiar"), ("GRUP SANITAR", r"\bg\.?\s*s\b|g\.s\.[fb]|w\.?c|grup sanitar"),
    ("SAS", r"\bsas\b"), ("SPATIU TEHNIC", r"tehnic|centrala"), ("ASTEPTARE", r"asteptare"),
    ("BAGAJE", r"bagaje"), ("BALCON", r"balcon"), ("TERASA", r"terasa"), ("SEPAREU", r"separeu"),
    ("SPALATOR", r"spalator"),
]
ROOM_RES = [(t, re.compile(r)) for t, r in ROOM_TYPES]
TREAD_RE = re.compile(r"(\d+)\s*T\.\s*@\s*([\d.]+)\s*m", re.I)
RISER_RE = re.compile(r"(\d+)\s*R\.\s*@\s*([\d.]+)\s*m", re.I)

DOOR_WIDTH_M = (0.5, 1.4)
WALL_THICKNESS_M = (0.05, 0.6)


# ------------------------------------------------------------------ utilitare


def text_of(e) -> str:
    return (ins.clean_mtext(e) if e.dxftype() == "MTEXT" else e.dxf.text).strip()


def room_type(label: str) -> str | None:
    t = ins.norm(label)
    if not t or len(t) > 50 or ins.SCALE_RE.search(t):
        return None
    t = re.sub(r"^\d+\s*\.\s*", "", t)  # „11.SALA ...” -> „sala ...”
    for typ, r in ROOM_RES:
        if r.search(t):
            return typ
    return None


def inside(p, lo, hi) -> bool:
    return lo[0] <= p[0] <= hi[0] and lo[1] <= p[1] <= hi[1]


def wcs_center(e, cache) -> np.ndarray | None:
    """Centrul real al unei entități. La blocuri NU folosim punctul de inserție: în SARMIS
    geometria blocurilor e definită direct în coordonatele planului, iar inserția e lângă (0,0)."""
    b = bbox.extents([e], cache=cache)
    return np.array([b.center.x, b.center.y]) if b.has_data else None


def arrow_direction(insert) -> np.ndarray | None:
    """Săgeata e un triunghi: vârful e opus laturii celei mai scurte."""
    for v in insert.virtual_entities():
        if v.dxftype() != "LWPOLYLINE":
            continue
        pts = np.array([(p.x, p.y) for p in v.vertices_in_wcs()])
        uniq = np.unique(np.round(pts, 6), axis=0)
        if len(uniq) != 3:
            continue
        sides = [np.linalg.norm(uniq[(i + 1) % 3] - uniq[(i + 2) % 3]) for i in range(3)]
        tip = uniq[int(np.argmin(sides))]
        base_mid = np.delete(uniq, int(np.argmin(sides)), axis=0).mean(axis=0)
        d = tip - base_mid
        n = np.linalg.norm(d)
        return d / n if n else None
    return None


# --------------------------------------------------------------------- scara


@dataclass
class StairNote:
    pos: np.ndarray
    treads: int
    tread_m: float
    risers: int | None = None
    riser_m: float | None = None


def stair_lattice(segs: np.ndarray, p: np.ndarray, radius: float = 0.9):
    """Găsește treptele lângă o notă: linii paralele cu pas regulat.

    Treptele pot fi linii duble (nas de treaptă), deci căutăm pasul care se repetă cel mai des
    între oricare două linii, nu doar între vecini. Returnează (pas, axa, segmentele treptelor).
    """
    mids = segs.mean(axis=1)
    d = segs[:, 1] - segs[:, 0]
    length = np.hypot(d[:, 0], d[:, 1])
    best = None
    for k in (0, 1):  # k=0: trepte verticale, offset pe x
        perp = np.abs(d[:, k]) < 1e-3 * np.maximum(length, 1e-9)
        sel = perp & np.all(np.abs(mids - p) < radius, axis=1) & (length > 0.2)
        off = np.unique(np.round(mids[sel, k], 3))
        if len(off) < 4:
            continue
        diffs = (off[None, :] - off[:, None])[np.triu_indices(len(off), 1)]
        diffs = np.round(diffs[(diffs > 0.06) & (diffs < 0.45)], 2)
        if not len(diffs):
            continue
        pitch, count = Counter(diffs).most_common(1)[0]
        pitch = float(diffs[np.abs(diffs - pitch) <= 0.01].mean())
        if count >= 4 and (best is None or count > best[0]):
            on = np.array([np.any(np.abs(np.abs(off - o) - pitch) < 0.08 * pitch) for o in off])
            lattice = set(off[on].tolist())
            idx = np.nonzero(sel)[0]
            chosen = idx[np.isin(np.round(mids[idx, k], 3), list(lattice))]
            best = (count, pitch, k, segs[chosen])
    return None if best is None else best[1:]


def estimate_scale(notes: list[StairNote], segs: np.ndarray) -> tuple[float | None, list[float]]:
    samples = []
    for n in notes:
        lat = stair_lattice(segs, n.pos)
        if lat:
            samples.append(n.tread_m / lat[0])
    if not samples:
        return None, []
    med = float(np.median(samples))
    inl = [s for s in samples if abs(s - med) <= 0.05 * med]
    return float(np.median(inl)), samples


# ---------------------------------------------------------------- extracție


@dataclass
class Sheet:
    lo: np.ndarray
    hi: np.ndarray
    title: str
    symbols: int = 0


@dataclass
class Floor:
    key: str
    level: int
    title: str
    scale: float
    scale_samples: list[float]
    origin: np.ndarray
    walls: np.ndarray
    doors: list[dict]
    stairs: list[dict]
    items: dict[str, list[dict]]
    rooms: list[dict]
    warnings: list[str] = field(default_factory=list)


class Extractor:
    def __init__(self, doc):
        self.doc = doc
        self.msp = doc.modelspace()
        self.cache = bbox.Cache()
        self.collector = ins.SegmentCollector(doc)
        self.allowed = [e for e in self.msp if ALLOWED_LAYERS.match(e.dxf.get("layer", "0"))]
        self.symbols = []  # (categorie, entitate, centru)
        for e in self.allowed:
            if e.dxftype() == "INSERT":
                for cat, r in BLOCKS.items():
                    if r.match(e.dxf.name):
                        c = wcs_center(e, self.cache)
                        if c is not None:
                            self.symbols.append((cat, e, c))
        self.texts = [(e, text_of(e)) for e in self.allowed if e.dxftype() in ("TEXT", "MTEXT")]

    def sheets(self, title_re: re.Pattern) -> list[Sheet]:
        zones = ins.plan_clusters(self.collector.collect(self.msp), max_n=50)
        out = []
        for lo, hi, _ in zones:
            titles = [t for e, t in self.texts if title_re.search(t) and inside(self._pos(e), lo, hi)]
            if titles:
                n = sum(inside(c, lo, hi) for _, _, c in self.symbols)
                out.append(Sheet(lo, hi, titles[0], n))
        return sorted(out, key=lambda s: -s.symbols)

    def _pos(self, e) -> np.ndarray:
        c = wcs_center(e, self.cache)
        if c is None:
            p = e.dxf.insert
            c = np.array([p.x, p.y])
        return c

    def floor(self, key: str, level: int, title_re: str, scale_override: float | None = None) -> Floor:
        rx = re.compile(title_re, re.I)
        sheets = self.sheets(rx)
        if not sheets:
            raise ValueError(f"nu găsesc nicio planșă cu titlul /{title_re}/")
        sheet = sheets[0]
        warnings = []
        if len(sheets) > 1:
            others = ", ".join(f"x≈{s.lo[0]:.0f} ({s.symbols} simboluri)" for s in sheets[1:])
            warnings.append(f"titlul „{sheet.title}” apare pe {len(sheets)} planșe; am ales x≈{sheet.lo[0]:.0f} "
                            f"cu {sheet.symbols} simboluri de siguranță (celelalte: {others})")
        lo, hi = sheet.lo, sheet.hi

        wall_ents = [e for e in self.allowed if WALL_LAYERS.match(e.dxf.layer)
                     and e.dxftype() in ("LINE", "LWPOLYLINE", "POLYLINE")]
        segs = self.collector.collect(wall_ents)
        segs = segs[np.all((segs.mean(axis=1) >= lo) & (segs.mean(axis=1) <= hi), axis=1)]
        arcs = [e for e in self.allowed if e.dxftype() == "ARC" and WALL_LAYERS.match(e.dxf.layer)
                and inside(self._arc_center(e), lo, hi)]

        notes = self._stair_notes(lo, hi)
        scale, samples = estimate_scale(notes, segs)
        if scale_override:
            warnings.append(f"scară impusă manual: {scale_override} (estimată: {scale})")
            scale = scale_override
        if not scale:
            raise ValueError(f"{key}: nu pot estima scara (nicio notă de treaptă); folosește --scale {key}=<factor>")

        all_doors = [d for d in (door_from_arc(a, segs, scale) for a in arcs) if d]
        b_lo, b_hi = self._building_bbox(all_doors, lo, hi, scale)
        in_b = np.all((segs >= b_lo) & (segs <= b_hi), axis=(1, 2))  # ambele capete în clădire
        walls = filter_walls(segs[in_b], scale)
        doors = [d for d in all_doors if inside(d["hinge"], b_lo, b_hi)]
        stairs = []
        for n in notes:
            if not inside(n.pos, b_lo, b_hi):
                continue
            lat = stair_lattice(segs, n.pos)
            if lat:
                _, axis, tread_segs = lat
                pts = tread_segs.reshape(-1, 2)
                stairs.append({"bbox": [pts.min(axis=0), pts.max(axis=0)], "axis": "x" if axis == 0 else "y",
                               "treads": n.treads, "tread_m": n.tread_m, "risers": n.risers, "riser_m": n.riser_m,
                               "note": n.pos})
        items = defaultdict(list)
        for cat, e, c in self.symbols:
            if not inside(c, b_lo, b_hi):
                continue
            it = {"pos": c, "block": e.dxf.name}
            if cat == "evacuation_arrows":
                it["dir"] = arrow_direction(e)
            items[cat].append(it)
        rooms = []
        for e, t in self.texts:
            typ = room_type(t)
            c = self._pos(e)
            if typ and inside(c, b_lo, b_hi):
                rooms.append({"name": re.sub(r"\s+", " ", t), "type": typ, "pos": c})

        origin = walls.reshape(-1, 2).min(axis=0) if len(walls) else b_lo
        return Floor(key, level, sheet.title, scale, samples, origin, walls, doors, stairs, dict(items), rooms, warnings)

    @staticmethod
    def _arc_center(a) -> np.ndarray:
        c = a.ocs().to_wcs(a.dxf.center)
        return np.array([c.x, c.y])

    def _stair_notes(self, lo, hi) -> list[StairNote]:
        treads, risers = [], []
        for e, t in self.texts:
            p = self._pos(e)
            if not inside(p, lo, hi):
                continue
            if m := TREAD_RE.search(t):
                treads.append(StairNote(p, int(m.group(1)), float(m.group(2))))
            if m := RISER_RE.search(t):
                risers.append((p, int(m.group(1)), float(m.group(2))))
        for n in treads:
            near = [r for r in risers if np.linalg.norm(r[0] - n.pos) < 0.4]
            if near:
                r = min(near, key=lambda r: np.linalg.norm(r[0] - n.pos))
                n.risers, n.riser_m = r[1], r[2]
        # aceeași notă suprapusă de două ori (copie peste copie) -> o singură rampă
        uniq = []
        for n in treads:
            if not any(np.linalg.norm(n.pos - u.pos) < 0.05 and n.tread_m == u.tread_m for u in uniq):
                uniq.append(n)
        return uniq

    def _building_bbox(self, doors, lo, hi, scale, pad_m: float = 2.5):
        """Clădirea = încadrarea „ancorelor” (uși, etichete de camere, simboluri) + 2,5 m.

        Chenarul planșei și cartușul (tabelul cu date) sunt tot pe 00PERETI, dar n-au uși,
        camere sau simboluri, așa că rămân în afară.
        """
        anchors = [d["hinge"] for d in doors]
        anchors += [self._pos(e) for e, t in self.texts if room_type(t) and inside(self._pos(e), lo, hi)]
        anchors += [c for _, _, c in self.symbols if inside(c, lo, hi)]
        if not anchors:
            return lo, hi
        a = np.array(anchors)
        pad = pad_m / scale
        return np.maximum(a.min(axis=0) - pad, lo), np.minimum(a.max(axis=0) + pad, hi)


def filter_walls(segs: np.ndarray, scale: float) -> np.ndarray:
    """Păstrează liniile care au o pereche paralelă la grosime de perete (fețele peretelui).

    Elimină hașura explodată (linii scurte la 45°) și detaliile mici; mobilierul desenat
    cu o singură linie nu are pereche și e eliminat.
    """
    if not len(segs):
        return segs
    d = segs[:, 1] - segs[:, 0]
    length = np.hypot(d[:, 0], d[:, 1]) * scale
    ang = np.degrees(np.arctan2(d[:, 1], d[:, 0])) % 180
    hatch = (np.abs(((ang - 45) + 90) % 180 - 90) < 1.5) | (np.abs(((ang - 135) + 90) % 180 - 90) < 1.5)
    ok = (length >= 0.1) & ~(hatch & (length < 1.0))
    segs, ang, length = segs[ok], ang[ok], length[ok]
    keep = np.zeros(len(segs), dtype=bool)
    bins = np.round(ang).astype(int) % 180
    t_lo, t_hi = WALL_THICKNESS_M[0] / scale, WALL_THICKNESS_M[1] / scale
    for a in np.unique(bins):
        group = np.nonzero(np.isin(bins, [a, (a - 1) % 180, (a + 1) % 180]))[0]
        own = group[bins[group] == a]
        th = math.radians(a)
        u, n = np.array([math.cos(th), math.sin(th)]), np.array([-math.sin(th), math.cos(th)])
        off = segs[group].mean(axis=1) @ n
        s0, s1 = segs[group, 0] @ u, segs[group, 1] @ u
        a0, a1 = np.minimum(s0, s1), np.maximum(s0, s1)
        pos = {g: i for i, g in enumerate(group)}
        for g in own:
            i = pos[g]
            dist = np.abs(off - off[i])
            cand = (dist >= t_lo) & (dist <= t_hi)
            overlap = np.minimum(a1, a1[i]) - np.maximum(a0, a0[i])
            if np.any(cand & (overlap >= 0.5 * np.minimum(a1 - a0, a1[i] - a0[i]))):
                keep[g] = True
    return segs[keep]


def door_from_arc(a, segs: np.ndarray, scale: float) -> dict | None:
    """Un arc de ~90° cu raza = lățimea foii de ușă. Balamaua e centrul arcului.

    Capătul arcului unde ajunge foaia desenată (linie spre balama) e poziția deschisă;
    celălalt capăt, pe linia peretelui, e poziția închisă -> golul ușii = balama..închis.
    """
    sweep = (a.dxf.end_angle - a.dxf.start_angle) % 360
    width = a.dxf.radius * scale
    if not (80 <= sweep <= 100 and DOOR_WIDTH_M[0] <= width <= DOOR_WIDTH_M[1]):
        return None
    hinge = Extractor._arc_center(a)
    p1 = np.array([a.start_point.x, a.start_point.y])
    p2 = np.array([a.end_point.x, a.end_point.y])
    tol = 0.05 * a.dxf.radius

    def has_leaf(p):
        for s in (segs[:, 0], segs[:, 1]):
            near_p = np.linalg.norm(s - p, axis=1) < tol
            other = segs[near_p][:, 1] if s is segs[:, 0] else segs[near_p][:, 0]
            for o in other:
                v1, v2 = o - p, hinge - p
                if np.linalg.norm(v1) > tol and abs(np.dot(v1, v2)) / (np.linalg.norm(v1) * np.linalg.norm(v2)) > 0.95:
                    return True
        return False

    leaf1, leaf2 = has_leaf(p1), has_leaf(p2)
    open_end, closed_end = (p1, p2) if leaf1 and not leaf2 else (p2, p1)
    return {"hinge": hinge, "closed_end": closed_end, "open_end": open_end, "width_m": round(width, 2),
            "leaf_found": bool(leaf1 or leaf2)}


# ------------------------------------------------------------------ ieșire


def to_m(p, floor: Floor) -> list[float]:
    return [round(float(v), 3) for v in (np.asarray(p, dtype=float) - floor.origin) * floor.scale]


def floor_to_json(floor: Floor, source: str) -> dict:
    W = (floor.walls.reshape(-1, 2).max(axis=0) - floor.origin) * floor.scale if len(floor.walls) else np.zeros(2)
    doors_w = [d["width_m"] for d in floor.doors]
    return {
        "source": source,
        "floor": floor.key,
        "level": floor.level,
        "title": floor.title,
        "units": "m",
        "origin": "colțul stânga-jos al pereților = (0,0)",
        "size_m": [round(float(W[0]), 2), round(float(W[1]), 2)],
        "scale": {
            "factor": round(floor.scale, 4),
            "method": "nota de treaptă „N T. @ x m” / pasul treptelor măsurat în desen",
            "samples": [round(s, 3) for s in floor.scale_samples],
            "check_door_width_median_m": round(float(np.median(doors_w)), 2) if doors_w else None,
        },
        "walls": [to_m(s[0], floor) + to_m(s[1], floor) for s in floor.walls],
        "doors": [{"hinge": to_m(d["hinge"], floor), "closed_end": to_m(d["closed_end"], floor),
                   "open_end": to_m(d["open_end"], floor), "width_m": d["width_m"], "leaf_found": d["leaf_found"]}
                  for d in floor.doors],
        "stairs": [{"bbox": to_m(s["bbox"][0], floor) + to_m(s["bbox"][1], floor), "axis": s["axis"],
                    "treads": s["treads"], "tread_m": s["tread_m"], "risers": s["risers"], "riser_m": s["riser_m"],
                    "note_pos": to_m(s["note"], floor)} for s in floor.stairs],
        **{cat: [{"pos": to_m(it["pos"], floor), "block": it["block"],
                  **({"dir": [round(float(v), 3) for v in it["dir"]] if it.get("dir") is not None else None}
                     if cat == "evacuation_arrows" else {})}
                 for it in floor.items.get(cat, [])] for cat in BLOCKS},
        "rooms": [{"name": r["name"], "type": r["type"], "pos": to_m(r["pos"], floor)} for r in floor.rooms],
        "warnings": floor.warnings,
        "notes": [
            "Pereții sunt segmente (ambele fețe ale peretelui), nu poligoane.",
            "Camerele sunt doar poziția etichetei, fără contur.",
            "Incendiul și senzorii nu sunt în acest fișier: sunt simulați separat.",
        ],
    }


STYLE = {
    "walls": ("#333333", "pereți"), "doors": ("#e67e22", "uși"), "stairs": ("#8e44ad", "scări"),
    "exits": ("#27ae60", "ieșiri (Exit)"), "evacuation_arrows": ("#2980b9", "săgeți evacuare"),
    "hydrants": ("#c0392b", "hidranți"), "extinguishers": ("#d35400", "stingătoare"), "rooms": ("#7f8c8d", "camere"),
}


def render_check(data: dict, out: Path) -> None:
    W, H = data["size_m"]
    fig, ax = plt.subplots(figsize=(16, max(4, 16 * H / max(W, 1))), dpi=130)
    walls = np.array(data["walls"]).reshape(-1, 2, 2) if data["walls"] else np.empty((0, 2, 2))
    ax.add_collection(LineCollection(walls, linewidths=0.8, colors=STYLE["walls"][0]))
    for d in data["doors"]:
        h, c, o = map(np.array, (d["hinge"], d["closed_end"], d["open_end"]))
        a0, a1 = (math.atan2(*(v - h)[::-1]) for v in (c, o))
        if a1 - a0 > math.pi:
            a1 -= 2 * math.pi
        elif a0 - a1 > math.pi:
            a1 += 2 * math.pi
        t = np.linspace(a0, a1, 12)
        r = d["width_m"]
        ax.plot(h[0] + r * np.cos(t), h[1] + r * np.sin(t), color=STYLE["doors"][0], lw=1)
        ax.plot([h[0], c[0]], [h[1], c[1]], color=STYLE["doors"][0], lw=2.5)
    for s in data["stairs"]:
        x0, y0, x1, y1 = s["bbox"]
        ax.add_patch(plt.Rectangle((x0, y0), x1 - x0, y1 - y0, fill=True, alpha=0.25, color=STYLE["stairs"][0]))
    for cat, marker in (("exits", "s"), ("hydrants", "o"), ("extinguishers", "^")):
        p = np.array([i["pos"] for i in data[cat]]).reshape(-1, 2)
        ax.scatter(p[:, 0], p[:, 1], s=60, marker=marker, color=STYLE[cat][0], zorder=5, edgecolor="white")
    arrows = [a for a in data["evacuation_arrows"] if a.get("dir")]
    if arrows:
        p = np.array([a["pos"] for a in arrows])
        v = np.array([a["dir"] for a in arrows])
        ax.quiver(p[:, 0], p[:, 1], v[:, 0], v[:, 1], color=STYLE["evacuation_arrows"][0], scale=40, width=0.003, zorder=6)
    for r in data["rooms"]:
        ax.text(*r["pos"], r["name"], fontsize=5, color=STYLE["rooms"][0], ha="center", va="center")
    handles = [Line2D([], [], color=STYLE["walls"][0], lw=1.5, label=f"pereți ({len(data['walls'])})"),
               Line2D([], [], color=STYLE["doors"][0], lw=2.5, label=f"uși ({len(data['doors'])})"),
               plt.Rectangle((0, 0), 1, 1, color=STYLE["stairs"][0], alpha=0.25, label=f"scări ({len(data['stairs'])})"),
               Line2D([], [], marker="s", ls="", color=STYLE["exits"][0], label=f"ieșiri ({len(data['exits'])})"),
               Line2D([], [], marker=r"$\rightarrow$", ls="", ms=12, color=STYLE["evacuation_arrows"][0],
                      label=f"săgeți evacuare ({len(data['evacuation_arrows'])})"),
               Line2D([], [], marker="o", ls="", color=STYLE["hydrants"][0], label=f"hidranți ({len(data['hydrants'])})"),
               Line2D([], [], marker="^", ls="", color=STYLE["extinguishers"][0],
                      label=f"stingătoare ({len(data['extinguishers'])})"),
               Line2D([], [], marker="$A$", ls="", color=STYLE["rooms"][0], label=f"camere ({len(data['rooms'])})")]
    ax.legend(handles=handles, loc="upper left", bbox_to_anchor=(1.01, 1), fontsize=9)
    ax.set_xlim(-1, W + 1)
    ax.set_ylim(-1, H + 1)
    ax.set_aspect("equal")
    ax.set_xlabel("x [m]")
    ax.set_ylabel("y [m]")
    ax.grid(lw=0.3, color="0.85")
    ax.set_title(f"{data['title']} — {W:.1f} × {H:.1f} m — scară ×{data['scale']['factor']}")
    fig.tight_layout()
    out.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(out, facecolor="white")
    plt.close(fig)


def main(argv: list[str] | None = None) -> int:
    # Consola Windows (cp1252) nu poate afișa diacriticele -> UnicodeEncodeError la print.
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("dxf", nargs="?", type=Path, default=DEFAULT_DXF)
    ap.add_argument("--floor", nargs=3, action="append", metavar=("CHEIE", "NIVEL", "REGEX_TITLU"),
                    help="etaj de extras (implicit: parter și etaj1 din SARMIS)")
    ap.add_argument("--scale", action="append", default=[], metavar="CHEIE=FACTOR", help="impune scara unui etaj")
    ap.add_argument("--out", type=Path, default=ROOT / "data")
    ap.add_argument("--name", default="sarmis", help="subfolder în data/")
    args = ap.parse_args(argv)

    floors = [(k, int(lv), rx) for k, lv, rx in args.floor] if args.floor else DEFAULT_FLOORS
    overrides = {k: float(v) for k, v in (s.split("=", 1) for s in args.scale)}
    print(f"Citesc {args.dxf.name} ...", flush=True)
    ex = Extractor(ezdxf.readfile(args.dxf))
    for key, level, rx in floors:
        fl = ex.floor(key, level, rx, overrides.get(key))
        data = floor_to_json(fl, args.dxf.name)
        out_dir = args.out / args.name / key
        out_dir.mkdir(parents=True, exist_ok=True)
        (out_dir / "floor.json").write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")
        render_check(data, out_dir / "floor.png")
        counts = ", ".join(f"{k} {len(data[k])}" for k in ("walls", "doors", "stairs", *BLOCKS, "rooms"))
        print(f"{key}: {data['title']} — {data['size_m'][0]} × {data['size_m'][1]} m, scară ×{data['scale']['factor']} "
              f"(uși mediana {data['scale']['check_door_width_median_m']} m)\n  {counts}\n  -> {out_dir}")
        for w in data["warnings"]:
            print("  ATENȚIE:", w)
    return 0


if __name__ == "__main__":
    sys.exit(main())

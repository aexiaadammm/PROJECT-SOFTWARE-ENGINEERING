"""Inspectează planurile DXF din plans/ și scrie un raport Markdown + previzualizări PNG.

Utilizare (din rădăcina proiectului, pe Windows):
    tools\\.venv\\Scripts\\python.exe tools\\inspect_dxf.py
    tools\\.venv\\Scripts\\python.exe tools\\inspect_dxf.py "plans\\IDSAI Netzsin.dxf"

Fișierele sunt procesate pe rând, de la cel mai mic la cel mai mare. Raportul
(docs/dxf_report.md) e rescris după fiecare fișier, deci rămâne util chiar dacă
un fișier mare eșuează.
"""
from __future__ import annotations

import argparse
import gc
import os
import re
import sys
import time
import unicodedata
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from pathlib import Path
from urllib.parse import quote

import ezdxf
import numpy as np
from ezdxf import recover
from ezdxf.path import make_path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
from matplotlib.collections import LineCollection  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
MAIN_TYPES = ["LINE", "LWPOLYLINE", "ARC", "INSERT", "TEXT", "MTEXT"]
MAX_SEGMENTS = 6_000_000  # limită pentru previzualizare (memorie/timp)
INSUNITS = {0: "fără unitate", 1: "inch", 2: "feet", 4: "mm", 5: "cm", 6: "m"}

# --------------------------------------------------------------------------- texte


def norm(s: str) -> str:
    """Minuscule, fără diacritice, spații simple."""
    s = unicodedata.normalize("NFKD", s)
    s = "".join(c for c in s if not unicodedata.combining(c))
    return re.sub(r"\s+", " ", s).strip().lower()


FLOOR_RE = re.compile(
    r"\b(parter|subsol|demisol|mansard\w*|acoperis\w*|terasa\w*|"
    r"etaj\w*\s*\d*|et\.\s*\d+|nivel\w*\s*[-+]?\d*|"
    r"[ps]\s*\+\s*\d+\s*e?|plan\w*\s+(parter|etaj|subsol|demisol|mansard|nivel|acoperis|invelitoare))\b"
)
ROOM_WORDS = (
    "camera birou birouri hol holul coridor culoar casa scarii scara scari wc grup sanitar toaleta "
    "baie dus vestiar depozit depozitare magazie sala hala atelier laborator bucatarie oficiu "
    "receptie sas spalator spalatorie tehnic centrala statie arhiva cantina productie ambalare "
    "intrare acces iesire rampa garaj parcare server magazin showroom restaurant bar salon "
    "cuptor frigorific linie imbuteliere preparare servire spatiu incapere zona camin "
    "room office storage stair corridor kitchen lobby hall"
).split()
ROOM_RE = re.compile(r"\b(" + "|".join(sorted(set(ROOM_WORDS), key=len, reverse=True)) + r")\b")
AREA_RE = re.compile(r"(s\s*=\s*)?\d+([.,]\d+)?\s*(mp|m2|m²)\b")
SCALE_RE = re.compile(r"\bscara\s*:|\bscara\s+1\s*[:/]")  # „Scara: 1/50” = scara desenului


def classify_text(raw: str) -> str | None:
    t = norm(raw)
    if not t or len(t) > 60 or SCALE_RE.search(t):
        return None
    if FLOOR_RE.search(t):
        return "floor"
    if ROOM_RE.search(t):
        return "room"
    return None


def clean_mtext(e) -> str:
    try:
        return e.plain_text()
    except Exception:  # MTEXT corupt
        return e.text


# ----------------------------------------------------------------- layere/blocuri

CATEGORIES = {
    "pereți": r"perete|pereti|zid|zidar|wall|beton|compartiment|gips|structur|stalp",
    "uși": r"usa|usi|door|tampl",
    "ferestre": r"fereastr|ferestre|window|geam",
    "scări": r"scara|scari|stair|trept|rampa",
    "ieșiri/evacuare": r"iesir|exit|evacu|evac|cale",
    "hidranți": r"hidrant|hydrant|\bhi\b|\bhe\b|\bhid",
    "stingătoare": r"stingat|extinct",
    "detectoare/alarmă": r"detect|\bfum\b|smoke|semnaliz|alarm|sdsi|\bdet\b|buton",
    "sprinklere": r"sprink|\bspk\b|\bspr\b",
    "conducte": r"conduct|teava|tevi|pipe|retea|\bdn\b",
}
CATEGORY_RES = {k: re.compile(v) for k, v in CATEGORIES.items()}


def categorize(name: str) -> list[str]:
    t = re.sub(r"[^a-z0-9]+", " ", norm(name))
    return [k for k, r in CATEGORY_RES.items() if r.search(t)]


# -------------------------------------------------------------------- geometrie


def matrix_to_affine(m) -> tuple[np.ndarray, np.ndarray]:
    """ezdxf Matrix44 folosește vectori-linie: p' = p @ M[:3,:3] + M[3,:3]."""
    a = np.array(list(m), dtype=float).reshape(4, 4)
    return a[:2, :2], a[3, :2]


def polyline_to_segments(pts: np.ndarray) -> np.ndarray:
    if len(pts) < 2:
        return np.empty((0, 2, 2))
    return np.stack([pts[:-1], pts[1:]], axis=1)


class SegmentCollector:
    """Transformă entitățile în segmente 2D; geometria fiecărui bloc e calculată o singură dată."""

    def __init__(self, doc):
        self.doc = doc
        self.cache: dict[str, np.ndarray] = {}
        self.truncated = False

    def entity_segments(self, e) -> np.ndarray | None:
        t = e.dxftype()
        try:
            if t == "LINE":
                s, en = e.dxf.start, e.dxf.end
                return np.array([[[s.x, s.y], [en.x, en.y]]])
            if t == "LWPOLYLINE" and not any(e.get_points("b")):
                pts = np.array(e.get_points("xy"), dtype=float)
                if e.closed and len(pts) > 1:
                    pts = np.vstack([pts, pts[:1]])
                return polyline_to_segments(pts)
            if t in ("LWPOLYLINE", "POLYLINE", "ARC", "CIRCLE", "ELLIPSE", "SPLINE"):
                p = make_path(e)
                cv = np.array([(v.x, v.y) for v in p.control_vertices()])
                if len(cv) == 0:
                    return None
                size = float(np.ptp(cv, axis=0).max()) or 1.0
                pts = np.array([(v.x, v.y) for v in p.flattening(distance=size * 0.01, segments=8)])
                return polyline_to_segments(pts)
            if t == "INSERT":
                return self.insert_segments(e)
        except Exception:
            return None
        return None

    def block_segments(self, name: str, depth: int) -> np.ndarray:
        if name in self.cache:
            return self.cache[name]
        self.cache[name] = np.empty((0, 2, 2))  # protecție la recursivitate
        block = self.doc.blocks.get(name)
        if block is None or depth > 8:
            return self.cache[name]
        parts = []
        for e in block:
            s = self.entity_segments(e) if e.dxftype() != "INSERT" else self.insert_segments(e, depth + 1)
            if s is not None and len(s):
                parts.append(s)
        self.cache[name] = np.concatenate(parts) if parts else np.empty((0, 2, 2))
        return self.cache[name]

    def insert_segments(self, ins, depth: int = 0) -> np.ndarray:
        local = self.block_segments(ins.dxf.name, depth)
        if not len(local):
            return local
        rot, off = matrix_to_affine(ins.matrix44())
        return (local.reshape(-1, 2) @ rot + off).reshape(-1, 2, 2)

    def collect(self, entities) -> np.ndarray:
        parts, total = [], 0
        for e in entities:
            s = self.entity_segments(e)
            if s is None or not len(s):
                continue
            parts.append(s)
            total += len(s)
            if total > MAX_SEGMENTS:
                self.truncated = True
                break
        return np.concatenate(parts) if parts else np.empty((0, 2, 2))


GRID = 96
MERGE = 0.02  # cât de aproape (față de mărimea lor) trebuie să fie două zone ca să fie unite


def _components(occ: np.ndarray) -> np.ndarray:
    """Etichetează celulele ocupate; vecinătate de 2 celule (tolerează goluri mici)."""
    labels = np.zeros(occ.shape, dtype=int)
    n = 0
    for start in zip(*np.nonzero(occ)):
        if labels[start]:
            continue
        n += 1
        labels[start] = n
        stack = [start]
        while stack:
            i, j = stack.pop()
            for di in range(-2, 3):
                for dj in range(-2, 3):
                    a, b = i + di, j + dj
                    if 0 <= a < occ.shape[0] and 0 <= b < occ.shape[1] and occ[a, b] and not labels[a, b]:
                        labels[a, b] = n
                        stack.append((a, b))
    return labels


def find_clusters(pts: np.ndarray, depth: int = 0) -> list[tuple[np.ndarray, np.ndarray, int]]:
    """Găsește zonele dense ale desenului (de obicei câte un plan / etaj).

    Planurile CAD au adesea mai multe planșe așezate departe una de alta plus obiecte
    rătăcite; o singură încadrare le-ar face pe toate niște puncte. Împărțim recursiv
    pe o grilă grosieră și păstrăm componentele conexe. Returnează (min, max, nr. puncte).
    """
    if len(pts) == 0:
        return []
    lo, hi = pts.min(axis=0), pts.max(axis=0)
    span = np.maximum(hi - lo, 1e-9)
    idx = np.clip(((pts - lo) / span * GRID).astype(int), 0, GRID - 1)
    counts = np.zeros((GRID, GRID), dtype=int)
    np.add.at(counts, (idx[:, 0], idx[:, 1]), 1)
    labels = _components(counts > 0)
    pt_labels = _merge_close(labels[idx[:, 0], idx[:, 1]], pts, span / GRID)
    comp_sizes = np.bincount(pt_labels)
    big = [c for c in np.argsort(-comp_sizes) if comp_sizes[c] >= 0.02 * len(pts)]
    if not big:
        return [(lo, hi, len(pts))]
    if len(big) == 1:
        sub = pts[pt_labels == big[0]]
        slo, shi = sub.min(axis=0), sub.max(axis=0)
        filled = np.prod(np.maximum(shi - slo, 1e-9)) / np.prod(span)
        if filled > 0.25 or depth >= 4:
            return [(slo, shi, len(sub))]
        return find_clusters(sub, depth + 1)
    out = []
    for c in big:
        sub = pts[pt_labels == c]
        out.extend(find_clusters(sub, depth + 1) if depth < 4 else [(sub.min(axis=0), sub.max(axis=0), len(sub))])
    return out


def _merge_close(pt_labels: np.ndarray, pts: np.ndarray, cell: np.ndarray) -> np.ndarray:
    """Unește componentele apropiate față de mărimea lor (camerele aceluiași plan).

    Două componente rămân separate doar dacă distanța dintre ele e mare față de
    dimensiunea lor — cum sunt planșele diferite așezate una lângă alta.
    """
    ids = np.unique(pt_labels)
    lo = np.array([pts[pt_labels == i].min(axis=0) for i in ids])
    hi = np.array([pts[pt_labels == i].max(axis=0) for i in ids])
    parent = np.arange(len(ids))

    def find(a):
        while parent[a] != a:
            parent[a] = parent[parent[a]]
            a = parent[a]
        return a

    changed = True
    while changed:
        changed = False
        roots = np.array([find(a) for a in range(len(ids))])
        glo = np.full((len(ids), 2), np.inf)
        ghi = np.full((len(ids), 2), -np.inf)
        np.minimum.at(glo, roots, lo)
        np.maximum.at(ghi, roots, hi)
        groups = np.unique(roots)
        g_lo, g_hi = glo[groups], ghi[groups]
        grow = (g_hi - g_lo).max(axis=1, keepdims=True) * MERGE + 2 * cell
        e_lo, e_hi = g_lo - grow, g_hi + grow
        for a in range(len(groups)):
            overlap = np.all((e_lo[a] <= e_hi) & (e_lo <= e_hi[a]), axis=1)
            overlap[a] = False
            for b in np.nonzero(overlap)[0]:
                ra, rb = find(groups[a]), find(groups[b])
                if ra != rb:
                    parent[rb] = ra
                    changed = True
            if changed:
                break
    root_of = {i: find(k) for k, i in enumerate(ids)}
    return np.array([root_of[i] for i in pt_labels]) if len(ids) < 50 else np.vectorize(root_of.get)(pt_labels)


def split_strip(segs: np.ndarray, lo: np.ndarray, hi: np.ndarray, bins: int = 400) -> list[tuple[np.ndarray, np.ndarray, int]]:
    """O zonă foarte alungită e de obicei un rând de planșe lipite: o tăiem la golurile de pe axa lungă.

    Golul se măsoară după acoperirea segmentelor (nu a punctelor), ca o linie lungă de
    chenar să nu pară goală între capetele ei.
    """
    mids = segs.mean(axis=1)
    inside = segs[np.all((mids >= lo) & (mids <= hi), axis=1)]
    size = hi - lo
    ax = int(np.argmax(size))
    tiny = size[ax] <= 1e-6 * (abs(hi[ax]) + 1)  # zonă degenerată (ex. o singură linie)
    if tiny or size[ax] < 3 * size[1 - ax] or len(inside) == 0:
        return [(lo, hi, 3 * len(inside))]
    s_lo = inside[:, :, ax].min(axis=1)
    s_hi = inside[:, :, ax].max(axis=1)
    a = np.clip(((s_lo - lo[ax]) / size[ax] * bins).astype(int), 0, bins - 1)
    b = np.clip(((s_hi - lo[ax]) / size[ax] * bins).astype(int), 0, bins - 1)
    diff = np.zeros(bins + 1, dtype=int)
    np.add.at(diff, a, 1)
    np.add.at(diff, b + 1, -1)
    occupied = np.cumsum(diff[:-1]) > 0
    run_id = np.cumsum(np.r_[True, occupied[1:] != occupied[:-1]])  # id pentru fiecare porțiune continuă
    seg_run = run_id[a]
    out = []
    for r in np.unique(seg_run):
        part = inside[seg_run == r].reshape(-1, 2)
        out.append((part.min(axis=0), part.max(axis=0), int(len(part) * 1.5)))
    return out or [(lo, hi, 3 * len(inside))]


def sample_points(segs: np.ndarray, max_per_seg: int = 64) -> np.ndarray:
    """Capete + mijloace, plus puncte de-a lungul liniilor lungi.

    Fără asta, un detaliu cu multe curbe (un cerc aproximat prin zeci de segmente) „cântărește”
    mai mult decât pereții și chenarul, care sunt puține linii lungi.
    """
    base = np.concatenate([segs[:, 0], segs[:, 1], segs.mean(axis=1)])
    lo, hi = np.percentile(base, 1, axis=0), np.percentile(base, 99, axis=0)
    cell = float(np.max(hi - lo)) / GRID
    if cell <= 0:
        return base
    length = np.hypot(*(segs[:, 1] - segs[:, 0]).T)
    k = np.minimum(np.ceil(length / cell), max_per_seg).astype(int)
    long_ = np.nonzero(k > 2)[0][:200_000]
    if not len(long_):
        return base
    t = np.concatenate([np.linspace(0, 1, n + 1)[1:-1] for n in k[long_]])
    idx = np.repeat(long_, k[long_] - 1)
    extra = segs[idx, 0] + (segs[idx, 1] - segs[idx, 0]) * t[:, None]
    return np.concatenate([base, extra])


def plan_clusters(segs: np.ndarray, max_n: int = 8) -> list[tuple[np.ndarray, np.ndarray, int]]:
    pts = sample_points(segs)
    clusters = [s for lo, hi, _ in find_clusters(pts) for s in split_strip(segs, lo, hi)]
    clusters = sorted(clusters, key=lambda c: -c[2])
    keep = [c for c in clusters if c[2] >= 0.03 * 3 * len(segs)]
    return keep[:max_n] or clusters[:1]


def render_png(segs: np.ndarray, out: Path, title: str) -> list[tuple[float, float, float, float]]:
    """Desenează fiecare zonă densă într-un panou separat. Returnează extinderile zonelor."""
    if not len(segs):
        return []
    clusters = plan_clusters(segs)
    n = len(clusters)
    cols = 1 if n == 1 else 2 if n <= 4 else 3 if n <= 6 else 4
    rows = -(-n // cols)
    fig, axes = plt.subplots(rows, cols, figsize=(16, 16 * rows / cols * 0.75), dpi=150, squeeze=False)
    mids = segs.mean(axis=1)
    extents = []
    for k, ax in enumerate(axes.flat):
        ax.axis("off")
        if k >= n:
            continue
        lo, hi, _ = clusters[k]
        pad = (hi - lo) * 0.02 + 1e-9
        inside = np.all((mids >= lo - pad) & (mids <= hi + pad), axis=1)
        ax.add_collection(LineCollection(segs[inside], linewidths=0.15, colors="black"))
        ax.set_xlim(lo[0] - pad[0], hi[0] + pad[0])
        ax.set_ylim(lo[1] - pad[1], hi[1] + pad[1])
        ax.set_aspect("equal")
        w, h = hi - lo
        ax.set_title(f"zona {k + 1}: {w:,.0f} × {h:,.0f} @ ({lo[0]:,.0f}, {lo[1]:,.0f})", fontsize=8)
        extents.append((lo[0], hi[0], lo[1], hi[1]))
    fig.suptitle(title, fontsize=11)
    fig.tight_layout()
    out.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(out, facecolor="white")
    plt.close(fig)
    return extents


# ---------------------------------------------------------------------- analiză


@dataclass
class FileReport:
    path: Path
    size_mb: float
    load_s: float = 0.0
    version: str = ""
    units: str = ""
    layouts: list[tuple[str, int]] = field(default_factory=list)
    layer_types: dict[str, Counter] = field(default_factory=dict)
    blocks: Counter = field(default_factory=Counter)
    block_layers: dict[str, Counter] = field(default_factory=dict)
    floor_texts: Counter = field(default_factory=Counter)
    floor_pos: dict[str, tuple[float, float]] = field(default_factory=dict)
    room_texts: Counter = field(default_factory=Counter)
    area_labels: int = 0
    total_texts: int = 0
    preview: Path | None = None
    zones: list[tuple[float, float, float, float]] = field(default_factory=list)
    truncated: bool = False
    error: str = ""
    notes: list[str] = field(default_factory=list)


def load(path: Path):
    try:
        return ezdxf.readfile(path), []
    except ezdxf.DXFStructureError:
        doc, auditor = recover.readfile(path)
        return doc, [f"fișier reparat la citire ({len(auditor.errors)} erori, {len(auditor.fixes)} corecturi)"]


def add_text(rep: FileReport, raw: str, insert=None) -> None:
    rep.total_texts += 1
    t = norm(raw)
    if AREA_RE.search(t) and len(t) < 20:
        rep.area_labels += 1
    kind = classify_text(raw)
    if kind is None:
        return
    label = re.sub(r"\s+", " ", raw).strip()
    if kind == "floor":
        rep.floor_texts[label] += 1
        if insert is not None and label not in rep.floor_pos:
            rep.floor_pos[label] = (insert.x, insert.y)
    else:
        rep.room_texts[label] += 1


def inspect_file(path: Path, previews_dir: Path | None) -> FileReport:
    rep = FileReport(path=path, size_mb=path.stat().st_size / 1e6)
    t0 = time.perf_counter()
    doc, rep.notes = load(path)
    rep.load_s = time.perf_counter() - t0
    rep.version = doc.dxfversion
    rep.units = INSUNITS.get(doc.header.get("$INSUNITS", 0), str(doc.header.get("$INSUNITS")))
    rep.layouts = [(lay.name, len(lay)) for lay in doc.layouts]

    msp = doc.modelspace()
    layer_types: dict[str, Counter] = defaultdict(Counter)
    block_layers: dict[str, Counter] = defaultdict(Counter)
    for e in msp:
        t = e.dxftype()
        layer = e.dxf.get("layer", "0")
        layer_types[layer][t] += 1
        if t == "INSERT":
            rep.blocks[e.dxf.name] += 1
            block_layers[e.dxf.name][layer] += 1
            for a in getattr(e, "attribs", []):
                add_text(rep, a.dxf.text, a.dxf.get("insert"))
        elif t == "TEXT":
            add_text(rep, e.dxf.text, e.dxf.get("insert"))
        elif t == "MTEXT":
            add_text(rep, clean_mtext(e), e.dxf.get("insert"))
    rep.layer_types = dict(layer_types)
    rep.block_layers = dict(block_layers)

    if previews_dir is not None:
        collector = SegmentCollector(doc)
        segs = collector.collect(msp)
        rep.truncated = collector.truncated
        out = previews_dir / (path.stem + ".png")
        try:
            rep.zones = render_png(segs, out, f"{path.name} — modelspace")
        except Exception as exc:  # analiza rămâne valabilă și fără imagine
            rep.notes.append(f"previzualizare eșuată: {type(exc).__name__}: {exc}")
            plt.close("all")
        rep.preview = out if rep.zones else None
        del segs, collector
    del doc, msp
    gc.collect()
    return rep


# ----------------------------------------------------------------------- raport


def md_escape(s: str) -> str:
    return s.replace("|", "\\|").replace("\n", " ")


def rel(p: Path, base: Path) -> str:
    """Link relativ la raport, cu spațiile codate (Markdown nu acceptă spații în URL)."""
    try:
        r = Path(os.path.relpath(Path(p).resolve(), base.resolve())).as_posix()
    except ValueError:  # alt disc pe Windows
        r = Path(p).resolve().as_posix()
    return quote(r)


def render_report(reports: list[FileReport], report_path: Path) -> str:
    base = report_path.parent
    lines = [
        "# Raport inspecție planuri DXF",
        "",
        "Generat de `tools/inspect_dxf.py`. Doar **modelspace**. Clasificarea layerelor, blocurilor și textelor "
        "e **euristică** (după cuvinte-cheie din nume), trebuie verificată pe previzualizare.",
        "",
        "## Rezumat",
        "",
        "| Fișier | MB | Citire (s) | Unități | Entități | Layere | Blocuri distincte | Texte etaj | Texte cameră |",
        "|---|---:|---:|---|---:|---:|---:|---:|---:|",
    ]
    for r in reports:
        if r.error:
            lines.append(f"| {md_escape(r.path.name)} | {r.size_mb:.1f} | – | – | EROARE: {md_escape(r.error)} | | | | |")
            continue
        n = sum(sum(c.values()) for c in r.layer_types.values())
        lines.append(
            f"| {md_escape(r.path.name)} | {r.size_mb:.1f} | {r.load_s:.1f} | {r.units} | {n} | "
            f"{len(r.layer_types)} | {len(r.blocks)} | {len(r.floor_texts)} | {len(r.room_texts)} |"
        )

    for r in reports:
        lines += ["", f"## {r.path.name}", ""]
        if r.error:
            lines.append(f"**Eroare:** {r.error}")
            continue
        lines.append(f"- Versiune DXF: {r.version}; unități ($INSUNITS): {r.units}; citit în {r.load_s:.1f} s")
        for k, (x0, x1, y0, y1) in enumerate(r.zones, 1):
            lines.append(f"- Zona {k}: {x1 - x0:,.0f} × {y1 - y0:,.0f} (unități desen) la ({x0:,.0f}, {y0:,.0f})")
        lines.append("- Layouts: " + ", ".join(f"{md_escape(n)} ({c})" for n, c in r.layouts))
        lines.append(f"- Texte totale: {r.total_texts}; etichete de suprafață (mp): {r.area_labels}")
        for note in r.notes:
            lines.append(f"- Notă: {note}")
        if r.preview:
            lines += ["", f"![preview]({rel(r.preview, base)})"]
            if r.truncated:
                lines.append(f"\n_Previzualizare trunchiată la {MAX_SEGMENTS:,} segmente._")

        # categorii euristice
        cat_layers: dict[str, list[str]] = defaultdict(list)
        for layer in r.layer_types:
            for c in categorize(layer):
                cat_layers[c].append(layer)
        cat_blocks: dict[str, list[str]] = defaultdict(list)
        for b in r.blocks:
            for c in categorize(b):
                cat_blocks[c].append(b)
        lines += ["", "### Elemente identificate (euristic)", "", "| Categorie | Layere | Blocuri (nr. inserări) |", "|---|---|---|"]
        for c in CATEGORIES:
            if c in cat_layers or c in cat_blocks:
                ls = ", ".join(f"`{md_escape(x)}`" for x in cat_layers.get(c, [])[:15])
                bs = ", ".join(f"`{md_escape(x)}` ({r.blocks[x]})" for x in sorted(cat_blocks.get(c, []), key=lambda b: -r.blocks[b])[:15])
                lines.append(f"| {c} | {ls} | {bs} |")

        lines += ["", "### Layere", "", "| Layer | Total | " + " | ".join(MAIN_TYPES) + " | Altele |", "|---|---:|" + "---:|" * (len(MAIN_TYPES) + 1)]
        for layer, cnt in sorted(r.layer_types.items(), key=lambda kv: -sum(kv[1].values())):
            other = {k: v for k, v in cnt.items() if k not in MAIN_TYPES}
            other_s = ", ".join(f"{k} {v}" for k, v in sorted(other.items(), key=lambda kv: -kv[1]))
            lines.append(
                f"| {md_escape(layer)} | {sum(cnt.values())} | "
                + " | ".join(str(cnt.get(t, 0) or "") for t in MAIN_TYPES)
                + f" | {md_escape(other_s)} |"
            )

        lines += ["", "### Blocuri folosite (INSERT în modelspace)", ""]
        if r.blocks:
            lines += ["| Bloc | Inserări | Layer principal |", "|---|---:|---|"]
            for b, c in r.blocks.most_common(60):
                main_layer = r.block_layers[b].most_common(1)[0][0]
                lines.append(f"| {md_escape(b)} | {c} | {md_escape(main_layer)} |")
            if len(r.blocks) > 60:
                rest = len(r.blocks) - 60
                lines.append(f"\n…și încă {rest} blocuri cu {sum(c for _, c in r.blocks.most_common()[60:])} inserări.")
        else:
            lines.append("Niciun INSERT.")

        lines += ["", "### Texte care par etaje / titluri de plan", ""]
        if r.floor_texts:
            for t, c in sorted(r.floor_texts.items(), key=lambda kv: (-kv[1], kv[0]))[:80]:
                pos = r.floor_pos.get(t)
                pos_s = f" @ ({pos[0]:,.0f}, {pos[1]:,.0f})" if pos else ""
                lines.append(f"- {md_escape(t)} ×{c}{pos_s}")
        else:
            lines.append("Niciunul găsit.")

        lines += ["", "### Texte care par nume de camere", ""]
        if r.room_texts:
            items = sorted(r.room_texts.items(), key=lambda kv: (-kv[1], kv[0]))
            lines.append(", ".join(f"{md_escape(t)} ×{c}" for t, c in items[:200]))
            if len(items) > 200:
                lines.append(f"\n…și încă {len(items) - 200} texte distincte.")
        else:
            lines.append("Niciunul găsit.")
    lines.append("")
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("files", nargs="*", type=Path, help="fișiere DXF (implicit: toate din plans/)")
    ap.add_argument("--plans", type=Path, default=ROOT / "plans")
    ap.add_argument("--report", type=Path, default=ROOT / "docs" / "dxf_report.md")
    ap.add_argument("--previews", type=Path, default=ROOT / "tools" / "previews")
    ap.add_argument("--no-png", action="store_true", help="nu genera previzualizări")
    args = ap.parse_args(argv)

    files = args.files or list(args.plans.glob("*.dxf"))
    files = sorted(files, key=lambda p: p.stat().st_size)
    if not files:
        print(f"Niciun fișier .dxf în {args.plans}", file=sys.stderr)
        return 1

    args.report.parent.mkdir(parents=True, exist_ok=True)
    reports: list[FileReport] = []
    for i, f in enumerate(files, 1):
        print(f"[{i}/{len(files)}] {f.name} ({f.stat().st_size / 1e6:.1f} MB) ...", flush=True)
        t0 = time.perf_counter()
        try:
            rep = inspect_file(f, None if args.no_png else args.previews)
        except Exception as exc:  # un fișier stricat nu oprește restul
            rep = FileReport(path=f, size_mb=f.stat().st_size / 1e6, error=f"{type(exc).__name__}: {exc}")
        reports.append(rep)
        args.report.write_text(render_report(reports, args.report), encoding="utf-8")
        status = rep.error or f"{len(rep.layer_types)} layere, {len(rep.blocks)} blocuri"
        print(f"      gata în {time.perf_counter() - t0:.1f} s — {status}", flush=True)
    print(f"Raport: {args.report}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

package com.fireevac.backend.route;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Instrucțiuni de navigare pas cu pas (ca la un GPS) din punctele unei rute. Coordonatele sunt în metri, cu axa y în
 * sus, deci un unghi pozitiv (sens trigonometric) înseamnă viraj la stânga.
 * <ol>
 * <li>Ruta se simplifică (Douglas–Peucker, {@value #SIMPLIFY_TOLERANCE_M} m), ca zig-zagurile mici de lângă uși să nu
 * devină viraje.</li>
 * <li>Virajele sunt colțurile unde direcția se schimbă cu cel puțin {@value #STRAIGHT_MAX_DEG}°. Colțurile la mai puțin
 * de {@value #MERGE_TURNS_M} m unul de altul se adună (două sferturi de viraj la dreapta = un viraj la dreapta).</li>
 * <li>Reperele vin din zona prin care trece ruta (cameră, hol, scară): la fiecare schimbare de zonă apare un pas.
 * Dacă un viraj e aproape, cele două se unesc („Ieși pe ușă în HOL și virează la stânga”).</li>
 * <li>Pentru fiecare pas se dă cel mai apropiat pericol (cameră cu foc, căldură sau fum — SIMULATE în demo), cu distanța
 * în linie dreaptă și direcția față de sensul de mers.</li>
 * </ol>
 * Clasa nu depinde de Spring sau de baza de date: planul vine prin {@link Plan}.
 */
public final class NavInstructions {

	/** Sub acest unghi (în grade) direcția e „înainte”. */
	static final double STRAIGHT_MAX_DEG = 20;
	/** Până la acest unghi virajul e „ușor”. */
	static final double SLIGHT_MAX_DEG = 45;
	/** Peste acest unghi e „întoarce-te”. */
	static final double U_TURN_MIN_DEG = 150;
	static final double SIMPLIFY_TOLERANCE_M = 0.3;
	static final double MERGE_TURNS_M = 1.0;
	/** O schimbare de zonă la cel mult atât de un viraj se descrie în același pas. */
	static final double ATTACH_M = 1.5;
	private static final double SAMPLE_M = 0.25;
	/** O zonă nouă contează doar dacă ruta rămâne în ea cel puțin atât (fără „intrări” de o clipă pe lângă scări). */
	static final double CONFIRM_M = 1.0;
	/** O ușă la cel mult atât de punctul unde se schimbă zona: „treci pe ușă”. */
	private static final double DOOR_NEAR_M = 1.0;
	/** Pericolul la mai puțin de atât e „aici”. */
	private static final double HERE_M = 0.5;
	/** Pași mai apropiați de atât de start sau de ieșire nu se mai dau separat. */
	private static final double EDGE_M = 0.3;

	private NavInstructions() {
	}

	// ---------------------------------------------------------------- tipuri

	public enum Turn {
		STRAIGHT("straight", "mergi înainte"),
		SLIGHT_LEFT("slight-left", "ține ușor stânga"),
		LEFT("turn-left", "virează la stânga"),
		SLIGHT_RIGHT("slight-right", "ține ușor dreapta"),
		RIGHT("turn-right", "virează la dreapta"),
		U_TURN("u-turn", "întoarce-te");

		public final String code;
		final String phrase;

		Turn(String code, String phrase) {
			this.code = code;
			this.phrase = phrase;
		}
	}

	/** Unde e pericolul față de sensul de mers. */
	public enum Side {
		AHEAD("ahead", "în față"), LEFT("left", "în stânga"), RIGHT("right", "în dreapta"), BEHIND("behind", "în spate"),
		HERE("here", "aici");

		public final String code;
		final String phrase;

		Side(String code, String phrase) {
			this.code = code;
			this.phrase = phrase;
		}
	}

	public enum ZoneKind {
		ROOM, HALL, STAIR
	}

	/** Zona unui punct: o cameră sau un hol (id-ul camerei) ori o scară (id negativ). */
	public record Zone(long id, String name, ZoneKind kind) {

		/** Camerele cu „SCAR” în nume sunt scări, cele cu „HOL” sau „CORIDOR” sunt holuri. */
		public static Zone room(long id, String name) {
			String n = name == null ? "" : name.toUpperCase(Locale.ROOT);
			ZoneKind kind = n.contains("SCAR") ? ZoneKind.STAIR
					: n.contains("HOL") || n.contains("CORIDOR") || n.contains("HALL") ? ZoneKind.HALL : ZoneKind.ROOM;
			return new Zone(id, name, kind);
		}
	}

	/** Ce trebuie știut despre plan. */
	public interface Plan {

		/** Zona în care e punctul, sau null (în afara camerelor cunoscute). */
		Zone zoneAt(Pt p);

		/** Distanța de la P la cea mai apropiată ușă. */
		double distanceToDoor(Pt p);
	}

	/** Planul unui etaj: zonele din {@link RoomMap}, scările și ușile din geometrie. */
	public static Plan plan(RoomMap rooms, FloorGeometry g) {
		java.util.Map<Long, String> names = new java.util.HashMap<>();
		for (FloorGeometry.Place r : rooms.rooms()) {
			names.put(r.id(), r.name());
		}
		return new Plan() {
			@Override
			public Zone zoneAt(Pt p) {
				List<FloorGeometry.Box> stairs = g.stairs();
				for (int i = 0; i < stairs.size(); i++) {
					FloorGeometry.Box b = stairs.get(i);
					double m = 0.3;
					if (p.x() >= b.minX() - m && p.x() <= b.maxX() + m && p.y() >= b.minY() - m && p.y() <= b.maxY() + m) {
						return new Zone(-(i + 1), "SCARĂ", ZoneKind.STAIR);
					}
				}
				Long id = rooms.roomAt(p);
				return id == null ? null : Zone.room(id, names.get(id));
			}

			@Override
			public double distanceToDoor(Pt p) {
				double best = Double.POSITIVE_INFINITY;
				for (FloorGeometry.DoorGeom d : g.doors()) {
					best = Math.min(best, Geom.distToSegment(p, d.hinge(), d.closedEnd()));
				}
				return best;
			}
		};
	}

	/** O cameră cu pericol: starea și punctele ei (pentru distanța până la cel mai apropiat colț al camerei). */
	public record HazardRoom(long roomId, String name, Hazard state, List<Pt> cells) {
	}

	public record NearHazard(long roomId, String room, Hazard state, double distanceM, Side side, String text) {
	}

	public record Step(Turn turn, String type, double distanceM, String text, String landmark, Pt point,
			NearHazard hazard) {
	}

	// ---------------------------------------------------------------- geometrie

	/** Unghiul virajului în B (de la AB la BC), în grade, între -180 și 180; pozitiv = stânga. */
	public static double turnDegrees(Pt a, Pt b, Pt c) {
		return angle(b.x() - a.x(), b.y() - a.y(), c.x() - b.x(), c.y() - b.y());
	}

	public static Turn classify(double degrees) {
		double d = Math.abs(degrees);
		if (d < STRAIGHT_MAX_DEG) {
			return Turn.STRAIGHT;
		}
		if (d >= U_TURN_MIN_DEG) {
			return Turn.U_TURN;
		}
		boolean left = degrees > 0;
		if (d < SLIGHT_MAX_DEG) {
			return left ? Turn.SLIGHT_LEFT : Turn.SLIGHT_RIGHT;
		}
		return left ? Turn.LEFT : Turn.RIGHT;
	}

	/** Unde e ținta față de cineva aflat în P care merge pe direcția (hx, hy). */
	public static Side side(Pt p, double hx, double hy, Pt target) {
		double tx = target.x() - p.x();
		double ty = target.y() - p.y();
		if (Math.hypot(tx, ty) < HERE_M) {
			return Side.HERE;
		}
		double a = angle(hx, hy, tx, ty);
		if (Math.abs(a) <= 45) {
			return Side.AHEAD;
		}
		if (Math.abs(a) >= 135) {
			return Side.BEHIND;
		}
		return a > 0 ? Side.LEFT : Side.RIGHT;
	}

	private static double angle(double ux, double uy, double vx, double vy) {
		return Math.toDegrees(Math.atan2(ux * vy - uy * vx, ux * vx + uy * vy));
	}

	/** Douglas–Peucker: păstrează capetele și punctele care se abat de la dreaptă cu mai mult de {@code tol}. */
	static List<Pt> simplify(List<Pt> pts, double tol) {
		List<Pt> clean = new ArrayList<>();
		for (Pt p : pts) {
			if (clean.isEmpty() || clean.get(clean.size() - 1).dist(p) > 1e-3) {
				clean.add(p);
			}
		}
		if (clean.size() < 3) {
			return clean;
		}
		boolean[] keep = new boolean[clean.size()];
		keep[0] = true;
		keep[clean.size() - 1] = true;
		dp(clean, 0, clean.size() - 1, tol, keep);
		List<Pt> out = new ArrayList<>();
		for (int i = 0; i < clean.size(); i++) {
			if (keep[i]) {
				out.add(clean.get(i));
			}
		}
		return out;
	}

	private static void dp(List<Pt> p, int i, int j, double tol, boolean[] keep) {
		double best = -1;
		int idx = -1;
		for (int k = i + 1; k < j; k++) {
			double d = Geom.distToSegment(p.get(k), p.get(i), p.get(j));
			if (d > best) {
				best = d;
				idx = k;
			}
		}
		if (idx >= 0 && best > tol) {
			keep[idx] = true;
			dp(p, i, idx, tol, keep);
			dp(p, idx, j, tol, keep);
		}
	}

	// ---------------------------------------------------------------- pași

	/** Polilinie cu lungimile cumulate, pentru „punctul de la s metri”. */
	private static final class Line {

		final List<Pt> pts;
		final double[] s;

		Line(List<Pt> pts) {
			this.pts = pts;
			this.s = new double[pts.size()];
			for (int i = 1; i < pts.size(); i++) {
				s[i] = s[i - 1] + pts.get(i - 1).dist(pts.get(i));
			}
		}

		double length() {
			return s[s.length - 1];
		}

		int segmentAt(double at) {
			for (int i = 0; i < s.length - 1; i++) {
				if (at < s[i + 1]) {
					return i;
				}
			}
			return s.length - 2;
		}

		Pt at(double at) {
			int i = segmentAt(at);
			double len = s[i + 1] - s[i];
			double t = len == 0 ? 0 : Math.max(0, Math.min(1, (at - s[i]) / len));
			Pt a = pts.get(i);
			Pt b = pts.get(i + 1);
			return new Pt(a.x() + t * (b.x() - a.x()), a.y() + t * (b.y() - a.y()));
		}

		/** Direcția de mers după punctul de la {@code at} (pe ultimul segment, la capăt). */
		double[] headingAfter(double at) {
			int i = segmentAt(Math.min(at + 1e-6, length()));
			Pt a = pts.get(i);
			Pt b = pts.get(i + 1);
			return new double[] { b.x() - a.x(), b.y() - a.y() };
		}
	}

	private static final class Event {

		final double s;
		double degrees;
		Zone from;
		Zone to;
		boolean door;

		Event(double s, double degrees) {
			this.s = s;
			this.degrees = degrees;
		}

		boolean hasTransition() {
			return to != null;
		}
	}

	private record Transition(double s, Zone from, Zone to) {
	}

	/**
	 * Pașii rutei: „start”, apoi virajele și schimbările de zonă, apoi „arrive” la ieșire. Distanța unui pas e cât se
	 * merge până la pasul următor.
	 */
	public static List<Step> build(List<Pt> route, Plan plan, List<HazardRoom> hazards, String startName,
			String exitLabel) {
		Line line = new Line(simplify(route, SIMPLIFY_TOLERANCE_M));
		List<Step> steps = new ArrayList<>();
		if (line.pts.size() < 2 || line.length() < 1e-6) {
			Pt p = route.isEmpty() ? new Pt(0, 0) : route.get(0);
			steps.add(arrive(p, new double[] { 1, 0 }, hazards, plan, exitLabel));
			return steps;
		}
		double total = line.length();

		List<Event> events = turns(line);
		for (Transition t : transitions(line, plan)) {
			Event near = null;
			for (Event e : events) {
				if (!e.hasTransition() && e.degrees != 0 && Math.abs(e.s - t.s) <= ATTACH_M
						&& (near == null || Math.abs(e.s - t.s) < Math.abs(near.s - t.s))) {
					near = e;
				}
			}
			Event target = near != null ? near : new Event(t.s, 0);
			target.from = t.from;
			target.to = t.to;
			target.door = plan.distanceToDoor(line.at(t.s)) <= DOOR_NEAR_M;
			if (near == null) {
				events.add(target);
			}
		}
		events.removeIf(e -> e.s < EDGE_M || e.s > total - EDGE_M);
		events.sort(Comparator.comparingDouble(e -> e.s));

		// start
		Pt start = line.pts.get(0);
		double firstEnd = events.isEmpty() ? total : events.get(0).s;
		double[] h0 = line.headingAfter(0);
		Zone startZone = plan.zoneAt(start);
		String startText = startName != null ? "Pornește din " + startName
				: startZone != null ? "Pornește din " + startZone.name() : "Pornește din punctul ales";
		steps.add(new Step(Turn.STRAIGHT, "start", round1(firstEnd), startText,
				startName != null ? startName : startZone != null ? startZone.name() : null, start,
				nearest(start, h0, hazards, plan)));

		for (int i = 0; i < events.size(); i++) {
			Event e = events.get(i);
			double next = i + 1 < events.size() ? events.get(i + 1).s : total;
			Pt p = line.at(e.s);
			double[] h = line.headingAfter(e.s);
			Turn turn = classify(e.degrees);
			String landmark;
			String text;
			if (e.hasTransition()) {
				landmark = e.to.name();
				text = enter(e) + " și " + turn.phrase;
			}
			else {
				Zone z = plan.zoneAt(line.at(Math.min(e.s + 0.5, total)));
				landmark = z != null ? z.name() : null;
				text = capitalize(turn.phrase);
			}
			steps.add(new Step(turn, turn.code, round1(next - e.s), text, landmark, p, nearest(p, h, hazards, plan)));
		}

		Pt end = line.pts.get(line.pts.size() - 1);
		steps.add(arrive(end, line.headingAfter(total), hazards, plan, exitLabel));
		return steps;
	}

	private static Step arrive(Pt p, double[] h, List<HazardRoom> hazards, Plan plan, String exitLabel) {
		String label = exitLabel != null ? exitLabel : "Ieșirea";
		return new Step(Turn.STRAIGHT, "arrive", 0, label + " — ai ajuns în siguranță", label, p,
				nearest(p, h, hazards, plan));
	}

	private static String enter(Event e) {
		if (e.to.kind() == ZoneKind.STAIR) {
			return "Ajungi la scară";
		}
		if (!e.door) {
			return "Continuă în " + e.to.name();
		}
		if (e.from != null && e.from.kind() == ZoneKind.ROOM) {
			return "Ieși pe ușă în " + e.to.name();
		}
		if (e.to.kind() == ZoneKind.ROOM) {
			return "Intră pe ușă în " + e.to.name();
		}
		return "Treci pe ușă în " + e.to.name();
	}

	/** Colțurile cu viraj, cu cele foarte apropiate adunate. */
	private static List<Event> turns(Line line) {
		List<Event> raw = new ArrayList<>();
		for (int i = 1; i < line.pts.size() - 1; i++) {
			double d = turnDegrees(line.pts.get(i - 1), line.pts.get(i), line.pts.get(i + 1));
			if (Math.abs(d) >= STRAIGHT_MAX_DEG) {
				raw.add(new Event(line.s[i], d));
			}
		}
		List<Event> merged = new ArrayList<>();
		double lastS = Double.NEGATIVE_INFINITY;
		for (Event e : raw) {
			Event prev = merged.isEmpty() ? null : merged.get(merged.size() - 1);
			if (prev != null && e.s - lastS < MERGE_TURNS_M) {
				prev.degrees = normalize(prev.degrees + e.degrees);
			}
			else {
				merged.add(e);
			}
			lastS = e.s;
		}
		merged.removeIf(e -> Math.abs(e.degrees) < STRAIGHT_MAX_DEG); // zig-zag care s-a anulat
		return merged;
	}

	private static double normalize(double deg) {
		double d = deg % 360;
		if (d > 180) {
			d -= 360;
		}
		if (d < -180) {
			d += 360;
		}
		return d;
	}

	/** Locurile unde ruta intră într-o zonă nouă (zona trebuie să se confirme pe {@value #CONFIRM_M} m). */
	private static List<Transition> transitions(Line line, Plan plan) {
		double total = line.length();
		List<Double> at = new ArrayList<>();
		List<Zone> zones = new ArrayList<>();
		for (double s = 0; s < total; s += SAMPLE_M) {
			at.add(s);
			zones.add(plan.zoneAt(line.at(s)));
		}
		at.add(total);
		zones.add(plan.zoneAt(line.at(total)));

		List<Transition> out = new ArrayList<>();
		Zone current = null;
		for (int i = 0; i < zones.size(); i++) {
			Zone z = zones.get(i);
			if (z == null) {
				continue;
			}
			if (current == null) {
				current = z;
				continue;
			}
			if (same(z, current)) {
				continue;
			}
			boolean confirmed = true;
			for (int j = i + 1; j < zones.size() && at.get(j) - at.get(i) < CONFIRM_M; j++) {
				if (zones.get(j) != null && !same(zones.get(j), z)) {
					confirmed = false;
					break;
				}
			}
			if (confirmed) {
				out.add(new Transition(at.get(i), current, z));
				current = z;
			}
		}
		return out;
	}

	/** Aceeași zonă pentru cine citește: același id, ambele scări, sau același nume (ex. două camere „BIROU”). */
	static boolean same(Zone a, Zone b) {
		if (a.id() == b.id() && a.kind() == b.kind()) {
			return true;
		}
		if (a.kind() == ZoneKind.STAIR && b.kind() == ZoneKind.STAIR) {
			return true;
		}
		return a.name() != null && a.name().equalsIgnoreCase(b.name());
	}

	/** Cel mai apropiat pericol de P (la egalitate, cel mai grav), sau null dacă nu e niciunul pe etaj. */
	static NearHazard nearest(Pt p, double[] heading, List<HazardRoom> hazards, Plan plan) {
		Zone here = plan.zoneAt(p);
		HazardRoom best = null;
		Pt bestPt = null;
		double bestD = Double.POSITIVE_INFINITY;
		for (HazardRoom h : hazards) {
			Pt closest = null;
			double d = Double.POSITIVE_INFINITY;
			if (here != null && here.kind() != ZoneKind.STAIR && here.id() == h.roomId()) {
				closest = p;
				d = 0;
			}
			else {
				for (Pt c : h.cells()) {
					double dc = c.dist(p);
					if (dc < d) {
						d = dc;
						closest = c;
					}
				}
			}
			if (closest == null) {
				continue;
			}
			boolean better = d < bestD - 0.5 || (d < bestD + 0.5 && best != null && h.state().ordinal() > best.state().ordinal())
					|| best == null;
			if (better) {
				best = h;
				bestPt = closest;
				bestD = d;
			}
		}
		if (best == null) {
			return null;
		}
		Side side = side(p, heading[0], heading[1], bestPt);
		String what = switch (best.state()) {
			case FIRE -> "Foc";
			case HEAT -> "Căldură";
			case SMOKE -> "Fum";
		};
		String text = side == Side.HERE ? what + " chiar aici, în " + best.name()
				: what + " la " + Math.round(bestD) + " m " + side.phrase + " (" + best.name() + ")";
		return new NearHazard(best.roomId(), best.name(), best.state(), round1(bestD), side, text);
	}

	private static String capitalize(String s) {
		return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private static double round1(double v) {
		return Math.round(v * 10) / 10.0;
	}

}

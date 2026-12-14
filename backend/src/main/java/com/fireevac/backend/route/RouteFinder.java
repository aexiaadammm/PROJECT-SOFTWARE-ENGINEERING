package com.fireevac.backend.route;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;

import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.NavGraph.Kind;
import com.fireevac.backend.route.RoomMap.HazardMap;

/**
 * Ruta de evacuare: A* pe {@link NavGraph} de la punctul de plecare până la cea mai apropiată ieșire (pe drum, nu
 * în linie dreaptă). Euristica e distanța în linie dreaptă până la cea mai apropiată ieșire liberă, deci e
 * admisibilă și prima ieșire scoasă din coadă e cea mai apropiată.
 * <p>
 * Zone blocate: nodurile din zonă, muchiile care o ating și ieșirile din zonă sunt excluse. O zonă care conține
 * chiar punctul de plecare e ignorată (omul e deja acolo; ruta trebuie să-l scoată).
 * <p>
 * Pericole pe camere ({@link Hazard}, din simularea incendiului): camerele cu foc sunt blocate (și ieșirile din
 * ele), iar un metru prin fum sau căldură costă de {@link Hazard#costFactor()} ori mai mult, așa că ruta le ocolește
 * când există alt drum. Lungimea raportată e tot cea reală, în metri. Ca și la zone, camera din care pleacă omul nu
 * e blocată.
 */
public final class RouteFinder {

	/** Ruta găsită: punctele (de la start la ieșire), lungimea în metri și ieșirea aleasă (index în exits). */
	public record Route(List<Pt> points, double lengthM, int exitIndex, Place exit) {
	}

	/** Nu există rută; mesajul e pentru utilizator. */
	public static final class NoRouteException extends RuntimeException {

		NoRouteException(String message) {
			super(message);
		}
	}

	/** Pasul la care se verifică distanța față de pereți pe o scurtătură. */
	private static final double SMOOTH_SAMPLE = 0.25;
	private static final double SMOOTH_CLEARANCE = 0.15;

	private RouteFinder() {
	}

	public static Route fromRoom(NavGraph g, long roomId, List<BlockedZone> zones) {
		return fromRoom(g, roomId, zones, HazardMap.NONE);
	}

	static Route fromRoom(NavGraph g, long roomId, List<BlockedZone> zones, HazardMap hazards) {
		Integer node = g.roomNodes.get(roomId);
		if (node == null) {
			throw new IllegalArgumentException("Camera " + roomId + " nu e pe acest etaj");
		}
		return search(g, g.nodes[node], node, zones, hazards);
	}

	public static Route fromPoint(NavGraph g, Pt start, List<BlockedZone> zones) {
		return fromPoint(g, start, zones, HazardMap.NONE);
	}

	static Route fromPoint(NavGraph g, Pt start, List<BlockedZone> zones, HazardMap hazards) {
		return search(g, start, -1, zones, hazards);
	}

	private static Route search(NavGraph g, Pt start, int startNode, List<BlockedZone> allZones,
			HazardMap allHazards) {
		List<BlockedZone> zones = allZones.stream().filter(z -> !z.contains(start)).toList();
		int startRef = startNode >= 0 ? startNode : nearest(g, start);
		HazardMap hazards = allHazards.leavingFrom(startRef);

		List<Integer> goals = new ArrayList<>();
		boolean anyOutsideZones = false;
		for (int i = 0; i < g.exitNodes.length; i++) {
			if (!inAny(zones, g.nodes[g.exitNodes[i]])) {
				anyOutsideZones = true;
				if (!Double.isInfinite(hazards.factor(g.exitNodes[i]))) {
					goals.add(i);
				}
			}
		}
		if (g.exitNodes.length == 0) {
			throw new NoRouteException("Etajul nu are ieșiri marcate în plan.");
		}
		if (!anyOutsideZones) {
			throw new NoRouteException("Toate ieșirile sunt în zone blocate.");
		}
		if (goals.isEmpty()) {
			throw new NoRouteException("Toate ieșirile sunt în camere cuprinse de foc.");
		}
		boolean[] isGoal = new boolean[g.nodes.length];
		Pt[] goalPos = new Pt[goals.size()];
		for (int k = 0; k < goals.size(); k++) {
			isGoal[g.exitNodes[goals.get(k)]] = true;
			goalPos[k] = g.nodes[g.exitNodes[goals.get(k)]];
		}

		// Un punct oarecare devine nod virtual (indexul n), legat de nodurile vizibile din jur.
		int n = g.nodes.length;
		int virtual = startNode >= 0 ? -1 : n;
		int source = startNode >= 0 ? startNode : virtual;
		List<Integer> startNeighbours = new ArrayList<>();
		if (virtual >= 0) {
			for (int j : g.nodesNear(start, NavGraph.SPECIAL_RADIUS)) {
				Pt[] snap = { null, g.kinds[j].snaps() ? g.nodes[j] : null };
				if (!g.walls.blocked(start, g.nodes[j], snap, NavGraph.SNAP) && !hitsAny(zones, start, g.nodes[j])) {
					startNeighbours.add(j);
				}
			}
			if (startNeighbours.isEmpty()) {
				throw new NoRouteException("Punctul ales nu e într-un spațiu accesibil (e pe un perete sau în afara planului).");
			}
		}

		double startFactor = startRef >= 0 ? hazards.factor(startRef) : 1.0;
		double[] dist = new double[n + 1];
		int[] parent = new int[n + 1];
		boolean[] done = new boolean[n + 1];
		Arrays.fill(dist, Double.POSITIVE_INFINITY);
		Arrays.fill(parent, -1);
		dist[source] = 0;
		PriorityQueue<double[]> open = new PriorityQueue<>((x, y) -> Double.compare(x[0], y[0]));
		open.add(new double[] { heuristic(start, goalPos), source });

		while (!open.isEmpty()) {
			int u = (int) open.poll()[1];
			if (done[u]) {
				continue;
			}
			done[u] = true;
			if (u < n && isGoal[u]) {
				return buildRoute(g, start, source, u, parent, zones, hazards, startFactor);
			}
			Pt pu = u == virtual ? start : g.nodes[u];
			if (u == virtual) {
				for (int v : startNeighbours) {
					relax(g, u, v, pu.dist(g.nodes[v]), startFactor, dist, parent, done, open, goalPos, zones, hazards,
							true);
				}
			}
			else {
				double fu = hazards.factor(u);
				for (int e = g.adjStart[u]; e < g.adjStart[u + 1]; e++) {
					relax(g, u, g.adjTo[e], g.adjLen[e], fu, dist, parent, done, open, goalPos, zones, hazards, false);
				}
			}
		}
		if (!hazards.isEmpty()) {
			throw new NoRouteException("Focul" + (zones.isEmpty() ? "" : " și zonele blocate")
					+ " taie toate drumurile spre ieșiri.");
		}
		throw new NoRouteException(zones.isEmpty()
				? "Din acest loc nu am găsit drum până la o ieșire fără a trece prin pereți (planul poate avea deschideri nemarcate)."
				: "Zonele blocate taie toate drumurile spre ieșiri.");
	}

	private static int nearest(NavGraph g, Pt p) {
		int best = -1;
		double bestD = Double.POSITIVE_INFINITY;
		for (int j : g.nodesNear(p, 1.0)) {
			double d = g.nodes[j].dist(p);
			if (d < bestD) {
				bestD = d;
				best = j;
			}
		}
		return best;
	}

	/** Costul muchiei = lungimea × media factorilor de pericol ai capetelor; nodurile cu foc nu se pot atinge. */
	private static void relax(NavGraph g, int u, int v, double len, double fu, double[] dist, int[] parent,
			boolean[] done, PriorityQueue<double[]> open, Pt[] goalPos, List<BlockedZone> zones, HazardMap hazards,
			boolean zonesChecked) {
		if (done[v]) {
			return;
		}
		double fv = hazards.factor(v);
		if (Double.isInfinite(fv)) {
			return;
		}
		double nd = dist[u] + len * (fu + fv) / 2;
		if (nd >= dist[v]) {
			return;
		}
		Pt pv = g.nodes[v];
		if (!zones.isEmpty() && !zonesChecked && (inAny(zones, pv) || hitsAny(zones, g.nodes[u], pv))) {
			return;
		}
		dist[v] = nd;
		parent[v] = u;
		open.add(new double[] { nd + heuristic(pv, goalPos), v });
	}

	private static double heuristic(Pt p, Pt[] goals) {
		double best = Double.POSITIVE_INFINITY;
		for (Pt goal : goals) {
			best = Math.min(best, p.dist(goal));
		}
		return best;
	}

	private static Route buildRoute(NavGraph g, Pt start, int source, int goal, int[] parent,
			List<BlockedZone> zones, HazardMap hazards, double startFactor) {
		List<Integer> ids = new ArrayList<>();
		for (int v = goal; v != -1; v = parent[v]) {
			ids.add(v);
			if (v == source) {
				break;
			}
		}
		Collections.reverse(ids);
		List<Pt> raw = new ArrayList<>(ids.size());
		List<Boolean> snaps = new ArrayList<>(ids.size());
		double[] factors = new double[ids.size()];
		for (int k = 0; k < ids.size(); k++) {
			int id = ids.get(k);
			boolean virtual = id >= g.nodes.length;
			raw.add(virtual ? start : g.nodes[id]);
			snaps.add(!virtual && g.kinds[id].snaps());
			factors[k] = virtual ? startFactor : hazards.factor(id);
		}
		List<Pt> points = smooth(g, raw, snaps, zones, hazards, factors);
		double length = 0;
		for (int i = 1; i < points.size(); i++) {
			length += points.get(i - 1).dist(points.get(i));
		}
		int exitIndex = -1;
		for (int i = 0; i < g.exitNodes.length; i++) {
			if (g.exitNodes[i] == goal) {
				exitIndex = i;
			}
		}
		return new Route(List.copyOf(points), length, exitIndex, g.exits.get(exitIndex));
	}

	/**
	 * Scoate zig-zagul grilei: din fiecare punct sare la cel mai îndepărtat punct următor vizibil direct (fără
	 * perete, fără zonă blocată și la cel puțin {@value #SMOOTH_CLEARANCE} m de pereți). Scurtătura nu are voie să
	 * intre într-o cameră mai periculoasă decât cele prin care trecea drumul original. Lungimea scade sau rămâne
	 * aceeași.
	 */
	static List<Pt> smooth(NavGraph g, List<Pt> raw, List<Boolean> snaps, List<BlockedZone> zones) {
		return smooth(g, raw, snaps, zones, HazardMap.NONE, new double[raw.size()]);
	}

	static List<Pt> smooth(NavGraph g, List<Pt> raw, List<Boolean> snaps, List<BlockedZone> zones, HazardMap hazards,
			double[] factors) {
		if (raw.size() <= 2) {
			return raw;
		}
		List<Pt> out = new ArrayList<>();
		out.add(raw.get(0));
		int i = 0;
		while (i < raw.size() - 1) {
			int j = i + 1;
			double worst = Math.max(factors[i], factors[j]);
			while (j + 1 < raw.size()) {
				double w = Math.max(worst, factors[j + 1]);
				if (!visible(g, raw.get(i), raw.get(j + 1), snaps.get(i), snaps.get(j + 1), zones, hazards, w)) {
					break;
				}
				worst = w;
				j++;
			}
			out.add(raw.get(j));
			i = j;
		}
		return out;
	}

	private static boolean visible(NavGraph g, Pt a, Pt b, boolean snapA, boolean snapB, List<BlockedZone> zones,
			HazardMap hazards, double maxFactor) {
		Pt[] snap = { snapA ? a : null, snapB ? b : null };
		if (g.walls.blocked(a, b, snap, NavGraph.SNAP) || hitsAny(zones, a, b)) {
			return false;
		}
		double len = a.dist(b);
		int steps = (int) Math.floor(len / SMOOTH_SAMPLE);
		for (int s = 1; s < steps; s++) {
			double t = s * SMOOTH_SAMPLE / len;
			Pt p = new Pt(a.x() + t * (b.x() - a.x()), a.y() + t * (b.y() - a.y()));
			boolean nearSnap = (snapA && p.dist(a) < NavGraph.SNAP + SMOOTH_CLEARANCE)
					|| (snapB && p.dist(b) < NavGraph.SNAP + SMOOTH_CLEARANCE);
			if (!nearSnap && g.walls.clearance(p, SMOOTH_CLEARANCE) < SMOOTH_CLEARANCE) {
				return false;
			}
			if (!hazards.isEmpty() && hazards.factorAt(p) > maxFactor) {
				return false;
			}
		}
		return true;
	}

	/** Un drum între două puncte oarecare (ruta de intervenție a pompierilor). */
	public record Path(List<Pt> points, double lengthM) {
	}

	/**
	 * Drumul cel mai sigur între două puncte de pe plan (ex. de la o intrare până la o persoană care cere ajutor), cu
	 * aceleași costuri ca la evacuare: camerele cu foc sunt blocate, fumul și căldura ocolite când se poate. Camera
	 * destinației nu e blocată (pompierul trebuie să ajungă la om), dar camera de pornire da: o intrare aflată în foc
	 * nu e bună. Ambele capete pot sta în grosimea peretelui (intrările sunt desenate acolo).
	 */
	static Path between(NavGraph g, Pt from, Pt to, List<BlockedZone> zones, HazardMap allHazards) {
		HazardMap hazards = allHazards.leavingFrom(nearest(g, to));
		int fromRef = nearest(g, from);
		int toRef = nearest(g, to);
		double fFrom = fromRef >= 0 ? hazards.factor(fromRef) : 1.0;
		double fTo = toRef >= 0 ? hazards.factor(toRef) : 1.0;
		if (Double.isInfinite(fFrom)) {
			throw new NoRouteException("Intrarea aleasă e într-o zonă cu foc; alege altă intrare.");
		}
		int n = g.nodes.length;
		int s = n;
		int t = n + 1;
		List<Integer> fromNeighbours = endpointNeighbours(g, from, zones);
		List<Integer> toNeighbours = endpointNeighbours(g, to, zones);
		if (fromNeighbours.isEmpty()) {
			throw new NoRouteException("Intrarea aleasă nu e legată de spațiul liber din plan.");
		}
		if (toNeighbours.isEmpty()) {
			throw new NoRouteException("Locul persoanei nu e într-un spațiu accesibil de pe plan.");
		}
		boolean[] isToNeighbour = new boolean[n];
		for (int v : toNeighbours) {
			isToNeighbour[v] = true;
		}
		Pt[] goal = { to };
		double[] dist = new double[n + 2];
		int[] parent = new int[n + 2];
		boolean[] done = new boolean[n + 2];
		Arrays.fill(dist, Double.POSITIVE_INFINITY);
		Arrays.fill(parent, -1);
		dist[s] = 0;
		PriorityQueue<double[]> open = new PriorityQueue<>((x, y) -> Double.compare(x[0], y[0]));
		open.add(new double[] { from.dist(to), s });
		while (!open.isEmpty()) {
			int u = (int) open.poll()[1];
			if (done[u]) {
				continue;
			}
			done[u] = true;
			if (u == t) {
				return buildPath(g, from, to, s, t, parent, zones, hazards, fFrom, fTo);
			}
			if (u == s) {
				for (int v : fromNeighbours) {
					relax(g, u, v, from.dist(g.nodes[v]), fFrom, dist, parent, done, open, goal, zones, hazards, true);
				}
				continue;
			}
			double fu = hazards.factor(u);
			for (int e = g.adjStart[u]; e < g.adjStart[u + 1]; e++) {
				relax(g, u, g.adjTo[e], g.adjLen[e], fu, dist, parent, done, open, goal, zones, hazards, false);
			}
			if (isToNeighbour[u]) {
				double nd = dist[u] + g.nodes[u].dist(to) * (fu + fTo) / 2;
				if (nd < dist[t]) {
					dist[t] = nd;
					parent[t] = u;
					open.add(new double[] { nd, t });
				}
			}
		}
		throw new NoRouteException(allHazards.isEmpty() && zones.isEmpty()
				? "Nu am găsit drum de la intrarea aleasă până la persoană fără a trece prin pereți."
				: "Focul taie toate drumurile de la intrarea aleasă până la persoană; încearcă altă intrare.");
	}

	/** Nodurile vizibile din jurul unui capăt virtual (poate sta în grosimea peretelui, ca o ieșire). */
	private static List<Integer> endpointNeighbours(NavGraph g, Pt p, List<BlockedZone> zones) {
		List<Integer> out = new ArrayList<>();
		for (int j : g.nodesNear(p, NavGraph.SPECIAL_RADIUS)) {
			Pt[] snap = { p, g.kinds[j].snaps() ? g.nodes[j] : null };
			if (!g.walls.blocked(p, g.nodes[j], snap, NavGraph.SNAP) && !hitsAny(zones, p, g.nodes[j])) {
				out.add(j);
			}
		}
		return out;
	}

	private static Path buildPath(NavGraph g, Pt from, Pt to, int s, int t, int[] parent, List<BlockedZone> zones,
			HazardMap hazards, double fFrom, double fTo) {
		List<Integer> ids = new ArrayList<>();
		for (int v = t; v != -1; v = parent[v]) {
			ids.add(v);
			if (v == s) {
				break;
			}
		}
		Collections.reverse(ids);
		List<Pt> raw = new ArrayList<>(ids.size());
		List<Boolean> snaps = new ArrayList<>(ids.size());
		double[] factors = new double[ids.size()];
		for (int k = 0; k < ids.size(); k++) {
			int id = ids.get(k);
			if (id == s || id == t) {
				raw.add(id == s ? from : to);
				snaps.add(true);
				factors[k] = id == s ? fFrom : fTo;
			}
			else {
				raw.add(g.nodes[id]);
				snaps.add(g.kinds[id].snaps());
				factors[k] = hazards.factor(id);
			}
		}
		List<Pt> points = smooth(g, raw, snaps, zones, hazards, factors);
		double length = 0;
		for (int i = 1; i < points.size(); i++) {
			length += points.get(i - 1).dist(points.get(i));
		}
		return new Path(List.copyOf(points), length);
	}

	private static boolean inAny(List<BlockedZone> zones, Pt p) {
		for (BlockedZone z : zones) {
			if (z.contains(p)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hitsAny(List<BlockedZone> zones, Pt a, Pt b) {
		for (BlockedZone z : zones) {
			if (z.intersects(a, b)) {
				return true;
			}
		}
		return false;
	}

}

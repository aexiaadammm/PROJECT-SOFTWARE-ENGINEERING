package com.fireevac.backend.route;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.fireevac.backend.route.FloorGeometry.DoorGeom;
import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.FloorGeometry.Segment;
import com.fireevac.backend.route.NavGraph.Kind;

/**
 * Împărțirea etajului pe camere, pentru simularea incendiului. Planul are doar eticheta camerei (fără contur),
 * așa că încăperile se deduc din graful de navigare:
 * <ol>
 * <li>Se „închid” ușile (linia golului, ușor prelungită); fiecare nod de grilă aparține etichetei celei mai apropiate
 * pe drum (fără a trece prin pereți sau uși). Exteriorul (spațiul liber de lângă marginea planului) concurează ca o
 * etichetă în plus, ca o cameră legată de afară printr-un gol nedesenat să nu se întindă afară. Spațiile la care nu
 * ajunge nicio etichetă (nișe închise, nenumite) nu aparțin nicio camere.</li>
 * <li>O zonă cu mai multe etichete (ex. hol lung cu două nume) se împarte astfel după distanța pe drum.</li>
 * <li>Două camere sunt vecine dacă o ușă le leagă sau dacă se ating direct, fără perete între ele.</li>
 * </ol>
 * Focul se extinde doar între camere vecine, deci nu trece prin pereți. Imuabil, ca și {@link NavGraph}.
 */
public final class RoomMap {

	/** Cât se prelungește linia ușii la fiecare capăt când se închide golul (tocul nu e desenat exact). */
	private static final double DOOR_CLOSE_EXTRA = 0.15;
	/** Raza în care se caută spațiul de o parte și de alta a unei uși. */
	private static final double DOOR_SIDE_RADIUS = 1.2;
	/** Proprietarul nodurilor de afară (nu aparțin nicio camere). */
	private static final int OUTSIDE = -2;
	/** Nodurile la cel mult atât de marginea planului, care o văd direct, sunt considerate afară. */
	private static final double OUTSIDE_BAND = 1.0;
	private static final double OUTSIDE_PUSH = 0.05;
	/** Exteriorul pornește cu atâția metri în urmă: la egalitate, spațiul rămâne al camerei. */
	private static final double OUTSIDE_HANDICAP = 2.0;
	/** Lângă o ieșire nu se pun surse de exterior. */
	private static final double EXIT_CLEAR_RADIUS = 2.0;

	private static boolean nearExit(FloorGeometry g, Pt p) {
		for (Place e : g.exits()) {
			if (e.pos().dist(p) < EXIT_CLEAR_RADIUS) {
				return true;
			}
		}
		return false;
	}

	private final List<Place> rooms;
	private final Map<Long, Integer> index;
	/** Camera (index în rooms) fiecărui nod din graf; -1 = în afara oricărei camere. */
	private final int[] nodeRoom;
	private final List<Set<Long>> neighbours;
	private final NavGraph graph;

	private RoomMap(List<Place> rooms, int[] nodeRoom, List<Set<Long>> neighbours, NavGraph graph) {
		this.rooms = rooms;
		this.nodeRoom = nodeRoom;
		this.neighbours = neighbours;
		this.graph = graph;
		this.index = new HashMap<>();
		for (int i = 0; i < rooms.size(); i++) {
			index.put(rooms.get(i).id(), i);
		}
	}

	public List<Place> rooms() {
		return rooms;
	}

	public boolean contains(long roomId) {
		return index.containsKey(roomId);
	}

	/** Camerele vecine (prin ușă sau fără perete între ele), ordonate după id. */
	public Set<Long> neighbours(long roomId) {
		Integer i = index.get(roomId);
		return i == null ? Set.of() : neighbours.get(i);
	}

	/** Camera în care se află punctul (după cel mai apropiat nod din graf), sau null. */
	public Long roomAt(Pt p) {
		int node = nearestNode(p, 1.0);
		if (node < 0 || nodeRoom[node] < 0) {
			return null;
		}
		return rooms.get(nodeRoom[node]).id();
	}

	/** Pozițiile nodurilor din cameră (pentru distanța până la ea), sau o listă goală. */
	public List<Pt> nodesIn(long roomId) {
		Integer idx = index.get(roomId);
		List<Pt> out = new ArrayList<>();
		if (idx == null) {
			return out;
		}
		for (int i = 0; i < nodeRoom.length; i++) {
			if (nodeRoom[i] == idx) {
				out.add(graph.nodes[i]);
			}
		}
		return out;
	}

	int nearestNode(Pt p, double r) {
		int best = -1;
		double bestD = Double.POSITIVE_INFINITY;
		for (int j : graph.nodesNear(p, r)) {
			double d = graph.nodes[j].dist(p);
			if (d < bestD) {
				bestD = d;
				best = j;
			}
		}
		return best;
	}

	/**
	 * Suprafața fiecărei camere, ca dreptunghiuri {x, y, lățime, înălțime} în metri (y = latura de jos): celulele de
	 * {@value NavGraph#STEP} m ale grilei din cameră, unite pe rânduri și apoi pe coloane. Spațiul de lângă pereți
	 * (sub {@value NavGraph#CLEARANCE} m) nu are noduri, deci nu e acoperit.
	 */
	public Map<Long, List<double[]>> areas() {
		final double s = NavGraph.STEP;
		Map<Integer, java.util.TreeMap<Integer, java.util.TreeSet<Integer>>> cells = new HashMap<>();
		for (int u = 0; u < nodeRoom.length; u++) {
			if (graph.kinds[u] != Kind.GRID || nodeRoom[u] < 0) {
				continue;
			}
			int i = (int) Math.round((graph.nodes[u].x() - s / 2) / s);
			int j = (int) Math.round((graph.nodes[u].y() - s / 2) / s);
			cells.computeIfAbsent(nodeRoom[u], k -> new java.util.TreeMap<>())
				.computeIfAbsent(j, k -> new java.util.TreeSet<>())
				.add(i);
		}
		Map<Long, List<double[]>> out = new java.util.LinkedHashMap<>();
		for (int r = 0; r < rooms.size(); r++) {
			List<double[]> rects = new ArrayList<>();
			var rows = cells.get(r);
			if (rows != null) {
				// Dreptunghiuri deschise: [i0, i1] → {i0, j0, i1, j1}; se prelungesc în sus cât rândul următor are
				// exact aceeași bucată.
				Map<Long, int[]> open = new HashMap<>();
				for (var row : rows.entrySet()) {
					int j = row.getKey();
					Map<Long, int[]> next = new HashMap<>();
					Integer start = null;
					Integer prev = null;
					for (int i : row.getValue()) {
						if (start == null) {
							start = i;
						}
						else if (i != prev + 1) {
							extend(open, next, start, prev, j);
							start = i;
						}
						prev = i;
					}
					extend(open, next, start, prev, j);
					open.values().forEach(o -> rects.add(rect(o, s)));
					open = next;
				}
				open.values().forEach(o -> rects.add(rect(o, s)));
			}
			out.put(rooms.get(r).id(), rects);
		}
		return out;
	}

	private static void extend(Map<Long, int[]> open, Map<Long, int[]> next, int i0, int i1, int j) {
		long key = ((long) i0 << 32) | (i1 & 0xffffffffL);
		int[] o = open.get(key);
		if (o != null && o[3] == j - 1) {
			open.remove(key);
			o[3] = j;
		}
		else {
			o = new int[] { i0, j, i1, j };
		}
		next.put(key, o);
	}

	private static double[] rect(int[] o, double s) {
		return new double[] { o[0] * s, o[1] * s, (o[2] - o[0] + 1) * s, (o[3] - o[1] + 1) * s };
	}

	/** Factorul de cost pe nod pentru pericolele date pe camere. */
	HazardMap hazards(Map<Long, Hazard> byRoom) {
		Map<Long, Double> factors = new HashMap<>();
		byRoom.forEach((id, h) -> {
			if (h != null) {
				factors.put(id, h.costFactor());
			}
		});
		return costs(factors);
	}

	/** Factorul de cost pe nod pentru factorii dați pe camere (1 = liber, ∞ = blocat). */
	HazardMap costs(Map<Long, Double> byRoom) {
		if (byRoom.isEmpty()) {
			return HazardMap.NONE;
		}
		double[] roomFactor = new double[rooms.size()];
		Arrays.fill(roomFactor, 1.0);
		byRoom.forEach((id, f) -> {
			Integer i = index.get(id);
			if (i != null && f != null && f > 0) {
				roomFactor[i] = f;
			}
		});
		return new HazardMap(this, nodeRoom, roomFactor);
	}

	public static RoomMap build(FloorGeometry g, NavGraph graph) {
		int n = graph.nodes.length;
		List<Segment> closures = new ArrayList<>();
		for (DoorGeom d : g.doors()) {
			double len = d.hinge().dist(d.closedEnd());
			if (len < 1e-6) {
				continue;
			}
			double ux = (d.closedEnd().x() - d.hinge().x()) / len;
			double uy = (d.closedEnd().y() - d.hinge().y()) / len;
			closures.add(new Segment(new Pt(d.hinge().x() - ux * DOOR_CLOSE_EXTRA, d.hinge().y() - uy * DOOR_CLOSE_EXTRA),
					new Pt(d.closedEnd().x() + ux * DOOR_CLOSE_EXTRA, d.closedEnd().y() + uy * DOOR_CLOSE_EXTRA)));
		}
		WallIndex closed = new WallIndex(closures);

		// 1. Fiecare nod de grilă aparține sursei celei mai apropiate pe drum (fără a trece prin pereți sau prin uși
		// închise): eticheta unei camere sau exteriorul (marginea planului). Așa, o cameră legată de exterior printr-un
		// gol nedesenat ca ușă nu „curge” afară, iar o zonă cu două etichete se împarte după distanța pe drum.
		List<Place> rooms = List.copyOf(g.rooms());
		int[] owner = new int[n];
		double[] dist = new double[n];
		Arrays.fill(owner, -1);
		Arrays.fill(dist, Double.POSITIVE_INFINITY);
		java.util.PriorityQueue<double[]> queue = new java.util.PriorityQueue<>((x, y) -> Double.compare(x[0], y[0]));
		for (int r = 0; r < rooms.size(); r++) {
			Integer roomNode = graph.roomNodes.get(rooms.get(r).id());
			int grid = roomNode == null ? -1 : nearestGridNeighbour(graph, closed, roomNode);
			if (grid >= 0 && dist[grid] > 0) {
				dist[grid] = 0;
				owner[grid] = r;
				queue.add(new double[] { 0, grid });
			}
		}
		double maxX = g.width();
		double maxY = g.height();
		for (Pt q : graph.nodes) {
			maxX = Math.max(maxX, q.x());
			maxY = Math.max(maxY, q.y());
		}
		for (int u = 0; u < n; u++) {
			// Golul unei ieșiri dă și el afară, dar spațiul din fața ieșirii e al camerei (holului) din care se iese.
			if (graph.kinds[u] == Kind.GRID && owner[u] < 0 && !nearExit(g, graph.nodes[u])
					&& seesOutside(graph, graph.nodes[u], maxX, maxY)) {
				dist[u] = OUTSIDE_HANDICAP;
				owner[u] = OUTSIDE;
				queue.add(new double[] { OUTSIDE_HANDICAP, u });
			}
		}
		while (!queue.isEmpty()) {
			double[] top = queue.poll();
			int u = (int) top[1];
			if (top[0] > dist[u]) {
				continue;
			}
			for (int e = graph.adjStart[u]; e < graph.adjStart[u + 1]; e++) {
				int v = graph.adjTo[e];
				double nd = dist[u] + graph.adjLen[e];
				if (graph.kinds[v] == Kind.GRID && nd < dist[v] && !closed.blocked(graph.nodes[u], graph.nodes[v])) {
					dist[v] = nd;
					owner[v] = owner[u];
					queue.add(new double[] { nd, v });
				}
			}
		}

		int[] nodeRoom = new int[n];
		Arrays.fill(nodeRoom, -1);
		for (int u = 0; u < n; u++) {
			if (graph.kinds[u] == Kind.GRID && owner[u] >= 0) {
				nodeRoom[u] = owner[u];
			}
		}
		for (int r = 0; r < rooms.size(); r++) {
			Integer roomNode = graph.roomNodes.get(rooms.get(r).id());
			if (roomNode != null) {
				nodeRoom[roomNode] = r;
			}
		}
		// Ușile, scările și ieșirile iau camera celui mai apropiat nod de grilă legat de ele.
		for (int u = 0; u < n; u++) {
			if (graph.kinds[u] != Kind.GRID && graph.kinds[u] != Kind.ROOM) {
				int grid = nearestGridNeighbour(graph, closed, u, nodeRoom);
				nodeRoom[u] = grid >= 0 ? nodeRoom[grid] : -1;
			}
		}

		// 2. Vecinii: camere care se ating fără perete sau ușă între ele + camerele de o parte și de alta a ușilor.
		List<Set<Long>> neighbours = new ArrayList<>();
		for (int r = 0; r < rooms.size(); r++) {
			neighbours.add(new TreeSet<>());
		}
		for (int u = 0; u < n; u++) {
			if (graph.kinds[u] != Kind.GRID || nodeRoom[u] < 0) {
				continue;
			}
			for (int e = graph.adjStart[u]; e < graph.adjStart[u + 1]; e++) {
				int v = graph.adjTo[e];
				if (v > u && graph.kinds[v] == Kind.GRID && nodeRoom[v] >= 0 && nodeRoom[v] != nodeRoom[u]
						&& !closed.blocked(graph.nodes[u], graph.nodes[v])) {
					link(neighbours, rooms, nodeRoom[u], nodeRoom[v]);
				}
			}
		}
		for (DoorGeom d : g.doors()) {
			int a = doorSide(graph, nodeRoom, d, 1);
			int b = doorSide(graph, nodeRoom, d, -1);
			if (a >= 0 && b >= 0 && a != b) {
				link(neighbours, rooms, a, b);
			}
		}
		List<Set<Long>> frozen = neighbours.stream().map(s -> (Set<Long>) java.util.Collections.unmodifiableSet(s)).toList();
		return new RoomMap(rooms, nodeRoom, frozen, graph);
	}

	private static void link(List<Set<Long>> neighbours, List<Place> rooms, int a, int b) {
		neighbours.get(a).add(rooms.get(b).id());
		neighbours.get(b).add(rooms.get(a).id());
	}

	/** Camera nodului de grilă cel mai apropiat de mijlocul ușii, pe partea {@code side}, vizibil din ușă. */
	private static int doorSide(NavGraph graph, int[] nodeRoom, DoorGeom d, int side) {
		double len = d.hinge().dist(d.closedEnd());
		if (len < 1e-6) {
			return -1;
		}
		Pt mid = new Pt((d.hinge().x() + d.closedEnd().x()) / 2, (d.hinge().y() + d.closedEnd().y()) / 2);
		double nx = -(d.closedEnd().y() - d.hinge().y()) / len;
		double ny = (d.closedEnd().x() - d.hinge().x()) / len;
		int best = -1;
		double bestD = Double.POSITIVE_INFINITY;
		for (int j : graph.nodesNear(mid, DOOR_SIDE_RADIUS)) {
			Pt p = graph.nodes[j];
			double along = side * ((p.x() - mid.x()) * nx + (p.y() - mid.y()) * ny);
			if (graph.kinds[j] != Kind.GRID || along < 0.05 || nodeRoom[j] < 0) {
				continue;
			}
			double dist = p.dist(mid);
			if (dist < bestD && !graph.walls.blocked(mid, p)) {
				bestD = dist;
				best = j;
			}
		}
		return best < 0 ? -1 : nodeRoom[best];
	}

	/**
	 * Nod în spațiul liber de lângă marginea planului, de unde marginea se vede direct (fără perete între): e afară.
	 * Un nod dintr-o cameră lipită de marginea planului are peretele exterior între el și margine.
	 */
	private static boolean seesOutside(NavGraph graph, Pt p, double maxX, double maxY) {
		Pt[] edges = { new Pt(-OUTSIDE_PUSH, p.y()), new Pt(maxX + OUTSIDE_PUSH, p.y()), new Pt(p.x(), -OUTSIDE_PUSH),
				new Pt(p.x(), maxY + OUTSIDE_PUSH) };
		for (Pt edge : edges) {
			if (p.dist(edge) <= OUTSIDE_BAND + OUTSIDE_PUSH && !graph.walls.blocked(p, edge)) {
				return true;
			}
		}
		return false;
	}

	private static int nearestGridNeighbour(NavGraph graph, WallIndex closed, int u) {
		return nearestGridNeighbour(graph, closed, u, null);
	}

	/** Cel mai apropiat vecin de grilă al nodului u (dacă {@code nodeRoom} e dat: doar dintre cei dintr-o cameră). */
	private static int nearestGridNeighbour(NavGraph graph, WallIndex closed, int u, int[] nodeRoom) {
		int best = -1;
		double bestD = Double.POSITIVE_INFINITY;
		for (int e = graph.adjStart[u]; e < graph.adjStart[u + 1]; e++) {
			int v = graph.adjTo[e];
			if (graph.kinds[v] == Kind.GRID && graph.adjLen[e] < bestD && (nodeRoom == null || nodeRoom[v] >= 0)
					&& !closed.blocked(graph.nodes[u], graph.nodes[v])) {
				bestD = graph.adjLen[e];
				best = v;
			}
		}
		return best;
	}

	/**
	 * Costul pe nod: factorul camerei în care se află nodul (1 = liber, ∞ = foc). Camera din care pleacă omul nu e
	 * niciodată blocată — ruta trebuie să-l scoată de acolo.
	 */
	static final class HazardMap {

		static final HazardMap NONE = new HazardMap(null, new int[0], new double[0]);

		private final RoomMap map;
		private final int[] nodeRoom;
		private final double[] roomFactor;

		private HazardMap(RoomMap map, int[] nodeRoom, double[] roomFactor) {
			this.map = map;
			this.nodeRoom = nodeRoom;
			this.roomFactor = roomFactor;
		}

		boolean isEmpty() {
			return map == null;
		}

		double factor(int node) {
			if (map == null || node >= nodeRoom.length || nodeRoom[node] < 0) {
				return 1.0;
			}
			return roomFactor[nodeRoom[node]];
		}

		/** Factorul în punctul P (cel mai apropiat nod din jur). */
		double factorAt(Pt p) {
			if (map == null) {
				return 1.0;
			}
			int node = map.nearestNode(p, 0.5);
			return node < 0 ? 1.0 : factor(node);
		}

		/** Aceeași hartă, dar camera nodului de start nu mai e blocată (rămâne doar scumpă). */
		HazardMap leavingFrom(int startNode) {
			if (map == null || startNode < 0 || nodeRoom[startNode] < 0
					|| !Double.isInfinite(roomFactor[nodeRoom[startNode]])) {
				return this;
			}
			double[] copy = roomFactor.clone();
			copy[nodeRoom[startNode]] = Hazard.HEAT.costFactor();
			return new HazardMap(map, nodeRoom, copy);
		}
	}

}

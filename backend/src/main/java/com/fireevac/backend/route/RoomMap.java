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
 * <li>Se „închid” ușile (linia golului, ușor prelungită) și se caută zonele de grilă legate între ele — fiecare
 * zonă e un spațiu mărginit de pereți și uși.</li>
 * <li>Fiecare etichetă cade într-o zonă; o zonă cu mai multe etichete (ex. hol lung cu două nume) se împarte după
 * cea mai apropiată etichetă. Zonele fără etichetă (exteriorul clădirii, nișe nenumite) nu aparțin nicio camere.</li>
 * <li>Două camere sunt vecine dacă o ușă le leagă sau dacă se ating direct, fără perete între ele.</li>
 * </ol>
 * Focul se extinde doar între camere vecine, deci nu trece prin pereți. Imuabil, ca și {@link NavGraph}.
 */
public final class RoomMap {

	/** Cât se prelungește linia ușii la fiecare capăt când se închide golul (tocul nu e desenat exact). */
	private static final double DOOR_CLOSE_EXTRA = 0.15;
	/** Raza în care se caută spațiul de o parte și de alta a unei uși. */
	private static final double DOOR_SIDE_RADIUS = 1.2;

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

	/** Factorul de cost pe nod pentru pericolele date pe camere. */
	HazardMap hazards(Map<Long, Hazard> byRoom) {
		if (byRoom.isEmpty()) {
			return HazardMap.NONE;
		}
		double[] roomFactor = new double[rooms.size()];
		Arrays.fill(roomFactor, 1.0);
		byRoom.forEach((id, h) -> {
			Integer i = index.get(id);
			if (i != null && h != null) {
				roomFactor[i] = h.costFactor();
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

		// 1. Zonele: componente conexe ale grilei, cu ușile închise.
		int[] parent = new int[n];
		for (int i = 0; i < n; i++) {
			parent[i] = i;
		}
		for (int u = 0; u < n; u++) {
			if (graph.kinds[u] != Kind.GRID) {
				continue;
			}
			for (int e = graph.adjStart[u]; e < graph.adjStart[u + 1]; e++) {
				int v = graph.adjTo[e];
				if (v > u && graph.kinds[v] == Kind.GRID && !closed.blocked(graph.nodes[u], graph.nodes[v])) {
					union(parent, u, v);
				}
			}
		}

		// 2. Eticheta fiecărei camere cade în zona celui mai apropiat nod de grilă legat direct de ea.
		List<Place> rooms = List.copyOf(g.rooms());
		Map<Integer, List<Integer>> roomsInZone = new HashMap<>();
		for (int r = 0; r < rooms.size(); r++) {
			Integer roomNode = graph.roomNodes.get(rooms.get(r).id());
			int grid = roomNode == null ? -1 : nearestGridNeighbour(graph, closed, roomNode);
			if (grid >= 0) {
				roomsInZone.computeIfAbsent(find(parent, grid), k -> new ArrayList<>()).add(r);
			}
		}

		int[] nodeRoom = new int[n];
		Arrays.fill(nodeRoom, -1);
		for (int u = 0; u < n; u++) {
			if (graph.kinds[u] == Kind.GRID) {
				nodeRoom[u] = closestLabel(roomsInZone.get(find(parent, u)), rooms, graph.nodes[u]);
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
				int grid = nearestGridNeighbour(graph, closed, u);
				nodeRoom[u] = grid >= 0 ? nodeRoom[grid] : -1;
			}
		}

		// 3. Vecinii: camere care se ating în aceeași zonă + camerele de o parte și de alta a fiecărei uși.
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
				if (graph.kinds[v] == Kind.GRID && nodeRoom[v] >= 0 && nodeRoom[v] != nodeRoom[u]
						&& find(parent, u) == find(parent, v)) {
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

	private static int nearestGridNeighbour(NavGraph graph, WallIndex closed, int u) {
		int best = -1;
		double bestD = Double.POSITIVE_INFINITY;
		for (int e = graph.adjStart[u]; e < graph.adjStart[u + 1]; e++) {
			int v = graph.adjTo[e];
			if (graph.kinds[v] == Kind.GRID && graph.adjLen[e] < bestD
					&& !closed.blocked(graph.nodes[u], graph.nodes[v])) {
				bestD = graph.adjLen[e];
				best = v;
			}
		}
		return best;
	}

	private static int closestLabel(List<Integer> candidates, List<Place> rooms, Pt p) {
		if (candidates == null) {
			return -1;
		}
		int best = candidates.get(0);
		double bestD = Double.POSITIVE_INFINITY;
		for (int r : candidates) {
			double d = rooms.get(r).pos().dist(p);
			if (d < bestD) {
				bestD = d;
				best = r;
			}
		}
		return best;
	}

	private static int find(int[] parent, int x) {
		while (parent[x] != x) {
			parent[x] = parent[parent[x]];
			x = parent[x];
		}
		return x;
	}

	private static void union(int[] parent, int a, int b) {
		int ra = find(parent, a);
		int rb = find(parent, b);
		if (ra != rb) {
			parent[ra] = rb;
		}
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

package com.fireevac.backend.route;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fireevac.backend.route.FloorGeometry.Box;
import com.fireevac.backend.route.FloorGeometry.DoorGeom;
import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.FloorGeometry.Segment;

/**
 * Graful de navigare al unui etaj.
 * <ul>
 * <li>Noduri: o grilă de puncte la {@value #STEP} m în spațiul liber (holuri, camere — tot unde se poate merge,
 * la cel puțin {@value #CLEARANCE} m de un perete), plus noduri speciale în camere (eticheta camerei), la uși
 * (mijlocul golului și câte un punct de fiecare parte), la scări (centrul) și la ieșiri.</li>
 * <li>Muchii: doar între noduri apropiate unde segmentul nu taie niciun perete; lungimea e distanța în metri.</li>
 * </ul>
 * Planurile CAD au linii care nu sunt pereți reali; înainte de construcție se scot canatele ușilor închise
 * (altfel fiecare ușă ar fi un zid) și treptele desenate în interiorul scărilor. Graful e imuabil și poate fi
 * folosit concurent din mai multe cereri.
 */
public final class NavGraph {

	enum Kind {
		GRID, ROOM, DOOR, STAIR, EXIT;

		/** Nodurile desenate frecvent peste o linie: pereții de lângă ele sunt ignorați în raza {@link #SNAP}. */
		boolean snaps() {
			return this == ROOM || this == STAIR || this == EXIT;
		}
	}

	/** Pasul grilei; un gol de ușă de 0,6 m are garantat cel puțin un nod. */
	static final double STEP = 0.25;
	/** Distanța minimă de la un nod de grilă la un perete. */
	static final double CLEARANCE = 0.2;
	/** Raza în care o ușă sau un punct de start ales pe plan se leagă de vecini. */
	static final double SPECIAL_RADIUS = 2.0;
	/**
	 * Raza pentru etichete de cameră, scări și ieșiri: eticheta poate sta în mijlocul unei zone cu mobilier
	 * desenat, departe de spațiul liber.
	 */
	static final double PLACE_RADIUS = 4.0;
	/** Pereții mai apropiați de atât de o ieșire / etichetă de cameră / scară nu blochează muchiile ei. */
	static final double SNAP = 0.35;

	private static final double GRID_RADIUS = STEP * 1.5;
	private static final double DOOR_SIDE_CLEARANCE = 0.1;
	private static final double[] DOOR_SIDE_OFFSETS = { 0.3, 0.45, 0.6 };

	final Pt[] nodes;
	final Kind[] kinds;
	/** Lista de adiacență compactă: vecinii nodului i sunt adjTo[adjStart[i] .. adjStart[i+1]). */
	final int[] adjStart;
	final int[] adjTo;
	final double[] adjLen;
	final WallIndex walls;
	final List<Place> exits;
	final int[] exitNodes;
	final Map<Long, Place> rooms;
	final Map<Long, Integer> roomNodes;
	private final PointIndex pointIndex;

	private NavGraph(Pt[] nodes, Kind[] kinds, int[] adjStart, int[] adjTo, double[] adjLen, WallIndex walls,
			List<Place> exits, int[] exitNodes, Map<Long, Place> rooms, Map<Long, Integer> roomNodes,
			PointIndex pointIndex) {
		this.nodes = nodes;
		this.kinds = kinds;
		this.adjStart = adjStart;
		this.adjTo = adjTo;
		this.adjLen = adjLen;
		this.walls = walls;
		this.exits = exits;
		this.exitNodes = exitNodes;
		this.rooms = rooms;
		this.roomNodes = roomNodes;
		this.pointIndex = pointIndex;
	}

	public int nodeCount() {
		return nodes.length;
	}

	public int edgeCount() {
		return adjTo.length / 2;
	}

	/** Nodurile aflate la cel mult {@code r} metri de P. */
	List<Integer> nodesNear(Pt p, double r) {
		return pointIndex.near(nodes, p, r);
	}

	public static NavGraph build(FloorGeometry g) {
		List<Segment> obstacles = obstacles(g);
		WallIndex walls = new WallIndex(obstacles);

		List<Pt> pts = new ArrayList<>();
		List<Kind> kinds = new ArrayList<>();

		double width = g.width();
		double height = g.height();
		for (Segment s : obstacles) {
			width = Math.max(width, Math.max(s.a().x(), s.b().x()));
			height = Math.max(height, Math.max(s.a().y(), s.b().y()));
		}
		for (double x = STEP / 2; x < width; x += STEP) {
			for (double y = STEP / 2; y < height; y += STEP) {
				Pt p = new Pt(x, y);
				if (walls.clearance(p, CLEARANCE) >= CLEARANCE) {
					pts.add(p);
					kinds.add(Kind.GRID);
				}
			}
		}

		for (DoorGeom d : g.doors()) {
			double len = d.hinge().dist(d.closedEnd());
			if (len < 1e-6) {
				continue;
			}
			Pt mid = new Pt((d.hinge().x() + d.closedEnd().x()) / 2, (d.hinge().y() + d.closedEnd().y()) / 2);
			double nx = -(d.closedEnd().y() - d.hinge().y()) / len;
			double ny = (d.closedEnd().x() - d.hinge().x()) / len;
			pts.add(mid);
			kinds.add(Kind.DOOR);
			for (int side : new int[] { 1, -1 }) {
				for (double off : DOOR_SIDE_OFFSETS) {
					Pt p = new Pt(mid.x() + side * nx * off, mid.y() + side * ny * off);
					if (walls.clearance(p, DOOR_SIDE_CLEARANCE) >= DOOR_SIDE_CLEARANCE) {
						pts.add(p);
						kinds.add(Kind.DOOR);
						break;
					}
				}
			}
		}

		for (Box s : g.stairs()) {
			pts.add(s.center());
			kinds.add(Kind.STAIR);
		}

		Map<Long, Place> rooms = new HashMap<>();
		Map<Long, Integer> roomNodes = new HashMap<>();
		for (Place r : g.rooms()) {
			rooms.put(r.id(), r);
			roomNodes.put(r.id(), pts.size());
			pts.add(r.pos());
			kinds.add(Kind.ROOM);
		}

		int[] exitNodes = new int[g.exits().size()];
		for (int i = 0; i < exitNodes.length; i++) {
			exitNodes[i] = pts.size();
			pts.add(g.exits().get(i).pos());
			kinds.add(Kind.EXIT);
		}

		Pt[] nodes = pts.toArray(Pt[]::new);
		Kind[] kindArr = kinds.toArray(Kind[]::new);
		PointIndex index = new PointIndex(nodes);
		EdgeList edges = new EdgeList(nodes.length);
		for (int i = 0; i < nodes.length; i++) {
			boolean iGrid = kindArr[i] == Kind.GRID;
			for (int j : index.near(nodes, nodes[i], iGrid ? GRID_RADIUS : PLACE_RADIUS)) {
				boolean jGrid = kindArr[j] == Kind.GRID;
				// Fiecare pereche o singură dată: grilă–grilă și special–special pentru j > i; special–grilă din
				// partea nodului special.
				if (j == i || (iGrid == jGrid && j < i) || (iGrid && !jGrid)) {
					continue;
				}
				if (!iGrid && nodes[i].dist(nodes[j]) > Math.max(radius(kindArr[i]), radius(kindArr[j]))) {
					continue;
				}
				Pt[] snap = { kindArr[i].snaps() ? nodes[i] : null, kindArr[j].snaps() ? nodes[j] : null };
				if (!walls.blocked(nodes[i], nodes[j], snap, SNAP)) {
					edges.add(i, j, nodes[i].dist(nodes[j]));
				}
			}
		}
		return edges.toGraph(nodes, kindArr, walls, List.copyOf(g.exits()), exitNodes, rooms, roomNodes, index);
	}

	private static double radius(Kind k) {
		return switch (k) {
			case GRID -> GRID_RADIUS;
			case DOOR -> SPECIAL_RADIUS;
			case ROOM, STAIR, EXIT -> PLACE_RADIUS;
		};
	}

	/** Pereții care contează ca obstacole: fără canatele ușilor închise și fără treptele din interiorul scărilor. */
	static List<Segment> obstacles(FloorGeometry g) {
		List<Segment> out = new ArrayList<>(g.walls().size());
		for (Segment w : g.walls()) {
			if (!isDoorLeaf(w, g.doors()) && !isStairTread(w, g.stairs())) {
				out.add(w);
			}
		}
		return out;
	}

	private static boolean isDoorLeaf(Segment w, List<DoorGeom> doors) {
		for (DoorGeom d : doors) {
			double len = d.hinge().dist(d.closedEnd());
			if (w.length() <= len + 0.1 && Geom.distToSegment(w.a(), d.hinge(), d.closedEnd()) < 0.08
					&& Geom.distToSegment(w.b(), d.hinge(), d.closedEnd()) < 0.08) {
				return true;
			}
		}
		return false;
	}

	/** Linie complet în conturul unei scări, dar nu pe una din laturile lui (acelea sunt pereții casei scării). */
	private static boolean isStairTread(Segment w, List<Box> stairs) {
		final double m = 0.05;
		final double e = 0.08;
		for (Box b : stairs) {
			boolean inside = in(w.a(), b, m) && in(w.b(), b, m);
			if (!inside) {
				continue;
			}
			boolean onEdge = (near(w.a().x(), b.minX(), e) && near(w.b().x(), b.minX(), e))
					|| (near(w.a().x(), b.maxX(), e) && near(w.b().x(), b.maxX(), e))
					|| (near(w.a().y(), b.minY(), e) && near(w.b().y(), b.minY(), e))
					|| (near(w.a().y(), b.maxY(), e) && near(w.b().y(), b.maxY(), e));
			if (!onEdge) {
				return true;
			}
		}
		return false;
	}

	private static boolean in(Pt p, Box b, double m) {
		return p.x() >= b.minX() - m && p.x() <= b.maxX() + m && p.y() >= b.minY() - m && p.y() <= b.maxY() + m;
	}

	private static boolean near(double a, double b, double e) {
		return Math.abs(a - b) < e;
	}

	/** Grilă de 1 m peste noduri, pentru căutarea vecinilor. */
	static final class PointIndex {

		private static final double CELL = 1.0;
		private final Map<Long, int[]> cells;

		PointIndex(Pt[] nodes) {
			Map<Long, List<Integer>> tmp = new HashMap<>();
			for (int i = 0; i < nodes.length; i++) {
				tmp.computeIfAbsent(key(cell(nodes[i].x()), cell(nodes[i].y())), k -> new ArrayList<>()).add(i);
			}
			cells = new HashMap<>(tmp.size() * 2);
			tmp.forEach((k, v) -> cells.put(k, v.stream().mapToInt(Integer::intValue).toArray()));
		}

		private static int cell(double v) {
			return (int) Math.floor(v / CELL);
		}

		private static long key(int cx, int cy) {
			return ((long) cx << 32) | (cy & 0xffffffffL);
		}

		List<Integer> near(Pt[] nodes, Pt p, double r) {
			List<Integer> out = new ArrayList<>();
			for (int cx = cell(p.x() - r); cx <= cell(p.x() + r); cx++) {
				for (int cy = cell(p.y() - r); cy <= cell(p.y() + r); cy++) {
					int[] ids = cells.get(key(cx, cy));
					if (ids == null) {
						continue;
					}
					for (int id : ids) {
						if (nodes[id].dist(p) <= r + 1e-9) {
							out.add(id);
						}
					}
				}
			}
			return out;
		}
	}

	/** Acumulează muchii neorientate și le transformă în lista de adiacență compactă. */
	private static final class EdgeList {

		private final int[] degree;
		private int[] a = new int[1024];
		private int[] b = new int[1024];
		private double[] len = new double[1024];
		private int size;

		EdgeList(int n) {
			degree = new int[n];
		}

		void add(int i, int j, double l) {
			if (size == a.length) {
				a = java.util.Arrays.copyOf(a, size * 2);
				b = java.util.Arrays.copyOf(b, size * 2);
				len = java.util.Arrays.copyOf(len, size * 2);
			}
			a[size] = i;
			b[size] = j;
			len[size] = l;
			size++;
			degree[i]++;
			degree[j]++;
		}

		NavGraph toGraph(Pt[] nodes, Kind[] kinds, WallIndex walls, List<Place> exits, int[] exitNodes,
				Map<Long, Place> rooms, Map<Long, Integer> roomNodes, PointIndex index) {
			int n = nodes.length;
			int[] start = new int[n + 1];
			for (int i = 0; i < n; i++) {
				start[i + 1] = start[i] + degree[i];
			}
			int[] fill = java.util.Arrays.copyOf(start, n);
			int[] to = new int[size * 2];
			double[] l = new double[size * 2];
			for (int e = 0; e < size; e++) {
				to[fill[a[e]]] = b[e];
				l[fill[a[e]]++] = len[e];
				to[fill[b[e]]] = a[e];
				l[fill[b[e]]++] = len[e];
			}
			return new NavGraph(nodes, kinds, start, to, l, walls, exits, exitNodes, Map.copyOf(rooms),
					Map.copyOf(roomNodes), index);
		}
	}

}

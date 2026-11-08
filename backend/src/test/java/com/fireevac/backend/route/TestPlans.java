package com.fireevac.backend.route;

import java.util.List;

import com.fireevac.backend.route.FloorGeometry.Box;
import com.fireevac.backend.route.FloorGeometry.DoorGeom;
import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.FloorGeometry.Segment;

/**
 * Plan sintetic 20 × 10 m pentru testele de incendiu (nu e un plan real; același plan e în
 * fixtures/floor-fire.json):
 *
 * <pre>
 *  y=10 +-----------+---------------+-----------+
 *       |  A (3,8)  |    M (10,8)   |  B (17,8) |
 *  y=6  +--+ +------+------+ +------+------+ +--+
 *  Vest    HV (3,5)  ușă D  HE (13,5)              Est
 *  (0,5)            (x=6)                         (20,5)
 *  y=4  +-------------------------------------------+
 *       |      C (10,2) — fără ușă                  |
 *  y=0  +-------------------------------------------+
 * </pre>
 *
 * Holul e împărțit de ușa D în HV (vest) și HE (est). A dă în HV, M și B dau în HE. C nu are nicio ușă.
 */
public final class TestPlans {

	public static final long A = 1, M = 2, B = 3, HV = 4, HE = 5, C = 6;
	public static final long EXIT_WEST = 101, EXIT_EAST = 102;

	private TestPlans() {
	}

	public static FloorGeometry corridorPlan() {
		List<Segment> walls = List.of(
				Segment.of(0, 0, 20, 0), Segment.of(0, 10, 20, 10), Segment.of(0, 0, 0, 4), Segment.of(0, 6, 0, 10),
				Segment.of(20, 0, 20, 4), Segment.of(20, 6, 20, 10),
				Segment.of(0, 4, 20, 4),
				Segment.of(0, 6, 2, 6), Segment.of(3, 6, 9, 6), Segment.of(10, 6, 17, 6), Segment.of(18, 6, 20, 6),
				Segment.of(6, 4, 6, 4.5), Segment.of(6, 5.5, 6, 6),
				Segment.of(6, 6, 6, 10), Segment.of(14, 6, 14, 10));
		List<DoorGeom> doors = List.of(door(2, 6, 3, 6), door(9, 6, 10, 6), door(17, 6, 18, 6), door(6, 4.5, 6, 5.5));
		List<Place> rooms = List.of(new Place(A, "A", new Pt(3, 8)), new Place(M, "M", new Pt(10, 8)),
				new Place(B, "B", new Pt(17, 8)), new Place(HV, "HOL VEST", new Pt(3, 5)),
				new Place(HE, "HOL EST", new Pt(13, 5)), new Place(C, "C", new Pt(10, 2)));
		List<Place> exits = List.of(new Place(EXIT_WEST, "Exit vest", new Pt(0, 5)),
				new Place(EXIT_EAST, "Exit est", new Pt(20, 5)));
		return new FloorGeometry(20, 10, walls, doors, List.<Box>of(), rooms, exits);
	}

	private static DoorGeom door(double x1, double y1, double x2, double y2) {
		return new DoorGeom(new Pt(x1, y1), new Pt(x2, y2));
	}

}

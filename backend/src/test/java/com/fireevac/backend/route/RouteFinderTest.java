package com.fireevac.backend.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fireevac.backend.route.FloorGeometry.Box;
import com.fireevac.backend.route.FloorGeometry.DoorGeom;
import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.FloorGeometry.Segment;
import com.fireevac.backend.route.RouteFinder.NoRouteException;
import com.fireevac.backend.route.RouteFinder.Route;

/**
 * Plan sintetic 20 × 10 m (nu e un plan real):
 *
 * <pre>
 *  y=10 +-----------+---------------+-----------+
 *       |  A (3,8)  |   C (10,8)    |  B (17,8) |
 *       |           |  fără ușă     |           |
 *  y=6  +--+ +------+---------------+------+ +--+
 *  Vest    ^ ușă A        hol                ^ ușă B    Est
 *  (0,5)                                               (20,5)
 *  y=4  +-------------------------------------------+
 *       |      spațiu închis (fără acces)           |
 *  y=0  +-------------------------------------------+
 * </pre>
 */
class RouteFinderTest {

	static final long ROOM_A = 10, ROOM_B = 20, ROOM_C = 30;
	static final long EXIT_WEST = 1, EXIT_EAST = 2;

	static FloorGeometry geometry;
	static NavGraph graph;

	@BeforeAll
	static void build() {
		List<Segment> walls = List.of(
				// contur, cu goluri la ieșirile din vest și est (y 4..6)
				Segment.of(0, 0, 20, 0), Segment.of(0, 10, 20, 10), Segment.of(0, 0, 0, 4), Segment.of(0, 6, 0, 10),
				Segment.of(20, 0, 20, 4), Segment.of(20, 6, 20, 10),
				// holul: perete de jos întreg, perete de sus cu ușile camerelor A (x 2..3) și B (x 17..18)
				Segment.of(0, 4, 20, 4), Segment.of(0, 6, 2, 6), Segment.of(3, 6, 17, 6), Segment.of(18, 6, 20, 6),
				// pereții dintre camere
				Segment.of(6, 6, 6, 10), Segment.of(14, 6, 14, 10),
				// canatul închis al ușii A, desenat peste gol: nu trebuie să blocheze
				Segment.of(2, 6.02, 3, 6.02), Segment.of(2, 5.98, 3, 5.98));
		geometry = new FloorGeometry(20, 10, walls,
				List.of(new DoorGeom(new Pt(2, 6), new Pt(3, 6)), new DoorGeom(new Pt(17, 6), new Pt(18, 6))),
				List.<Box>of(),
				List.of(new Place(ROOM_A, "A", new Pt(3, 8)), new Place(ROOM_B, "B", new Pt(17, 8)),
						new Place(ROOM_C, "C", new Pt(10, 8))),
				List.of(new Place(EXIT_WEST, "Exit vest", new Pt(0, 5)), new Place(EXIT_EAST, "Exit est", new Pt(20, 5))));
		graph = NavGraph.build(geometry);
	}

	@Test
	void roomsOnDifferentSidesChooseDifferentExits() {
		Route a = RouteFinder.fromRoom(graph, ROOM_A, List.of());
		Route b = RouteFinder.fromRoom(graph, ROOM_B, List.of());

		assertThat(a.exit().id()).isEqualTo(EXIT_WEST);
		assertThat(b.exit().id()).isEqualTo(EXIT_EAST);
		// A (3,8) → ușa (2.5,6) → ieșirea (0,5): ~2.1 + ~2.7 m
		assertThat(a.lengthM()).isBetween(4.5, 6.0);
		assertThat(a.points().get(0)).isEqualTo(new Pt(3, 8));
		assertThat(a.points().get(a.points().size() - 1)).isEqualTo(new Pt(0, 5));
		assertNoWallCrossed(a);
		assertNoWallCrossed(b);
	}

	@Test
	void blockedZoneOnTheWayLeadsToTheOtherExit() {
		// Holul dintre ușa camerei A și ieșirea din vest e blocat.
		BlockedZone fire = BlockedZone.circle(1.2, 5, 0.9);

		Route a = RouteFinder.fromRoom(graph, ROOM_A, List.of(fire));

		assertThat(a.exit().id()).isEqualTo(EXIT_EAST);
		assertThat(a.lengthM()).isGreaterThan(15);
		for (int i = 1; i < a.points().size(); i++) {
			assertThat(fire.intersects(a.points().get(i - 1), a.points().get(i))).as("segmentul %d atinge zona", i)
				.isFalse();
		}
		assertNoWallCrossed(a);
	}

	@Test
	void lengthIsSumOfSegments() {
		Route b = RouteFinder.fromRoom(graph, ROOM_B, List.of());
		double sum = 0;
		for (int i = 1; i < b.points().size(); i++) {
			sum += b.points().get(i - 1).dist(b.points().get(i));
		}
		assertThat(b.lengthM()).isCloseTo(sum, org.assertj.core.data.Offset.offset(1e-9));
	}

	@Test
	void anyPointOnThePlanCanBeAStart() {
		Route r = RouteFinder.fromPoint(graph, new Pt(18.5, 5), List.of());

		assertThat(r.exit().id()).isEqualTo(EXIT_EAST);
		assertThat(r.points().get(0)).isEqualTo(new Pt(18.5, 5));
		assertThat(r.lengthM()).isBetween(1.4, 1.6);
	}

	@Test
	void roomWithoutDoorHasNoRoute() {
		assertThatThrownBy(() -> RouteFinder.fromRoom(graph, ROOM_C, List.of()))
			.isInstanceOf(NoRouteException.class)
			.hasMessageContaining("fără a trece prin pereți");
	}

	@Test
	void pointOutsideThePlanIsRejected() {
		assertThatThrownBy(() -> RouteFinder.fromPoint(graph, new Pt(40, 40), List.of()))
			.isInstanceOf(NoRouteException.class)
			.hasMessageContaining("nu e într-un spațiu accesibil");
	}

	@Test
	void blockingBothSidesLeavesNoRoute() {
		List<BlockedZone> zones = List.of(BlockedZone.circle(1.2, 5, 0.9), BlockedZone.circle(10, 5, 1.2));

		assertThatThrownBy(() -> RouteFinder.fromRoom(graph, ROOM_A, zones)).isInstanceOf(NoRouteException.class)
			.hasMessageContaining("Zonele blocate");
	}

	@Test
	void zoneAroundTheStartIsIgnoredSoThePersonCanLeave() {
		Route a = RouteFinder.fromRoom(graph, ROOM_A, List.of(BlockedZone.circle(3, 8, 1)));

		assertThat(a.exit().id()).isEqualTo(EXIT_WEST);
	}

	@Test
	void doorLeafIsNotAnObstacle() {
		assertThat(NavGraph.obstacles(geometry)).hasSize(geometry.walls().size() - 2);
	}

	void assertNoWallCrossed(Route r) {
		for (int i = 1; i < r.points().size(); i++) {
			Pt p = r.points().get(i - 1), q = r.points().get(i);
			for (Segment w : NavGraph.obstacles(geometry)) {
				assertThat(Geom.crosses(p.x(), p.y(), q.x(), q.y(), w.a().x(), w.a().y(), w.b().x(), w.b().y()))
					.as("segmentul %s → %s taie peretele %s", p, q, w)
					.isFalse();
			}
		}
	}

}

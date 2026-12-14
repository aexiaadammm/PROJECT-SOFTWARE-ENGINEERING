package com.fireevac.backend.route;

import static com.fireevac.backend.route.TestPlans.A;
import static com.fireevac.backend.route.TestPlans.B;
import static com.fireevac.backend.route.TestPlans.C;
import static com.fireevac.backend.route.TestPlans.EXIT_EAST;
import static com.fireevac.backend.route.TestPlans.EXIT_WEST;
import static com.fireevac.backend.route.TestPlans.HE;
import static com.fireevac.backend.route.TestPlans.HV;
import static com.fireevac.backend.route.TestPlans.M;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fireevac.backend.route.RouteFinder.NoRouteException;
import com.fireevac.backend.route.RouteFinder.Route;

/** Camerele și ruta pe planul {@link TestPlans#corridorPlan()}, cu foc (simulat) în unele camere. */
class RouteWithFireTest {

	static NavGraph graph;
	static RoomMap rooms;

	@BeforeAll
	static void build() {
		FloorGeometry g = TestPlans.corridorPlan();
		graph = NavGraph.build(g);
		rooms = RoomMap.build(g, graph);
	}

	@Test
	void roomsAreNeighboursOnlyThroughDoors() {
		assertThat(rooms.neighbours(A)).containsExactly(HV);
		assertThat(rooms.neighbours(HV)).containsExactly(A, HE);
		assertThat(rooms.neighbours(HE)).containsExactly(M, B, HV);
		assertThat(rooms.neighbours(M)).containsExactly(HE);
		// C are pereți comuni cu holul, dar nicio ușă.
		assertThat(rooms.neighbours(C)).isEmpty();
	}

	@Test
	void pointsFallInTheRightRoom() {
		assertThat(rooms.roomAt(new Pt(1, 5))).isEqualTo(HV);
		assertThat(rooms.roomAt(new Pt(7, 5))).isEqualTo(HE);
		assertThat(rooms.roomAt(new Pt(12, 9))).isEqualTo(M);
		assertThat(rooms.roomAt(new Pt(18, 2))).isEqualTo(C);
	}

	@Test
	void roomAreasCoverEachRoomWithoutOverlap() {
		Map<Long, List<double[]>> areas = rooms.areas();

		assertThat(areas).containsOnlyKeys(A, M, B, HV, HE, C);
		assertThat(inside(areas.get(HV), new Pt(1, 5))).isTrue();
		assertThat(inside(areas.get(HV), new Pt(7, 5))).isFalse();
		assertThat(inside(areas.get(HE), new Pt(7, 5))).isTrue();
		assertThat(inside(areas.get(M), new Pt(12, 9))).isTrue();
		// Camera A: 6 × 4 m minus banda de lângă pereți → între 15 și 24 m².
		assertThat(area(areas.get(A))).isBetween(15.0, 24.0);
		// Celulele sunt unite: puține dreptunghiuri, nu câte unul pe celulă.
		assertThat(areas.get(A).size()).isLessThan(10);
		double total = areas.values().stream().mapToDouble(RouteWithFireTest::area).sum();
		assertThat(total).isLessThanOrEqualTo(200.0);
		for (var e : areas.entrySet()) {
			for (double[] r : e.getValue()) {
				Pt center = new Pt(r[0] + r[2] / 2, r[1] + r[3] / 2);
				assertThat(rooms.roomAt(center)).as("centrul dreptunghiului %s", center).isEqualTo(e.getKey());
			}
		}
	}

	@Test
	void roomWithAnUndrawnOpeningDoesNotSpillOutside() {
		// Clădire 10 × 10 cu o singură cameră; peretele din est are un gol (fără ușă) spre curtea de 10 × 10 din
		// dreapta, care e tot în conturul planului.
		FloorGeometry g = new FloorGeometry(20, 10,
				List.of(FloorGeometry.Segment.of(0, 0, 10, 0), FloorGeometry.Segment.of(0, 10, 10, 10),
						FloorGeometry.Segment.of(0, 0, 0, 10), FloorGeometry.Segment.of(10, 0, 10, 4),
						FloorGeometry.Segment.of(10, 6, 10, 10)),
				List.of(), List.of(), List.of(new FloorGeometry.Place(1, "SALA", new Pt(5, 5))), List.of());
		RoomMap map = RoomMap.build(g, NavGraph.build(g));

		assertThat(map.roomAt(new Pt(1, 1))).isEqualTo(1L);
		assertThat(map.roomAt(new Pt(9, 9))).isEqualTo(1L);
		assertThat(map.roomAt(new Pt(14, 5))).isNull();
		assertThat(map.roomAt(new Pt(18, 1))).isNull();
	}

	private static boolean inside(List<double[]> rects, Pt p) {
		return rects.stream()
			.anyMatch(r -> p.x() >= r[0] && p.x() <= r[0] + r[2] && p.y() >= r[1] && p.y() <= r[1] + r[3]);
	}

	private static double area(List<double[]> rects) {
		return rects.stream().mapToDouble(r -> r[2] * r[3]).sum();
	}

	@Test
	void withoutFireTheNearestExitIsWest() {
		Route r = RouteFinder.fromRoom(graph, M, List.of(), rooms.hazards(Map.of()));

		assertThat(r.exit().id()).isEqualTo(EXIT_WEST);
	}

	@Test
	void routeAvoidsRoomOnFire() {
		Route r = RouteFinder.fromRoom(graph, M, List.of(), rooms.hazards(Map.of(HV, Hazard.FIRE)));

		assertThat(r.exit().id()).isEqualTo(EXIT_EAST);
		assertNotThrough(r, HV);
	}

	@Test
	void smokeIsAvoidedWhenThereIsAnotherWay() {
		Route r = RouteFinder.fromRoom(graph, M, List.of(), rooms.hazards(Map.of(HV, Hazard.SMOKE)));

		assertThat(r.exit().id()).isEqualTo(EXIT_EAST);
		assertNotThrough(r, HV);
	}

	@Test
	void smokeIsCrossedWhenItIsTheOnlyWay() {
		// Din A singura ieșire e prin HV (spre vest) sau prin HV + HE (spre est).
		Route r = RouteFinder.fromRoom(graph, A, List.of(), rooms.hazards(Map.of(HV, Hazard.SMOKE)));

		assertThat(r.exit().id()).isEqualTo(EXIT_WEST);
	}

	@Test
	void personInBurningRoomStillGetsOut() {
		Route r = RouteFinder.fromRoom(graph, M, List.of(), rooms.hazards(Map.of(M, Hazard.FIRE)));

		assertThat(r.exit().id()).isEqualTo(EXIT_WEST);
	}

	@Test
	void fireBetweenRoomAndAllExitsLeavesNoRoute() {
		assertThatThrownBy(
				() -> RouteFinder.fromRoom(graph, M, List.of(), rooms.hazards(Map.of(HE, Hazard.FIRE, HV, Hazard.FIRE))))
			.isInstanceOf(NoRouteException.class)
			.hasMessageContaining("cuprinse de foc");
		assertThatThrownBy(() -> RouteFinder.fromRoom(graph, A, List.of(), rooms.hazards(Map.of(HV, Hazard.FIRE))))
			.isInstanceOf(NoRouteException.class)
			.hasMessageContaining("Focul");
	}

	@Test
	void rescueRouteFromAnEntranceAvoidsTheFire() {
		// Pompierii intră pe la est (20, 5) spre o persoană din M; holul de vest arde.
		RouteFinder.Path p = RouteFinder.between(graph, new Pt(20, 5), new Pt(10, 8.5), List.of(),
				rooms.hazards(Map.of(HV, Hazard.FIRE)));

		assertThat(p.points().get(0)).isEqualTo(new Pt(20, 5));
		assertThat(p.points().get(p.points().size() - 1)).isEqualTo(new Pt(10, 8.5));
		assertThat(p.lengthM()).isBetween(10.0, 16.0);
		assertNotThrough(new Route(p.points(), p.lengthM(), 0, null), HV);
	}

	@Test
	void rescueReachesAPersonInABurningRoomButNotThroughOtherFire() {
		// Persoana e chiar în camera care arde: camera destinației nu e blocată.
		RouteFinder.Path p = RouteFinder.between(graph, new Pt(20, 5), new Pt(10, 8.5), List.of(),
				rooms.hazards(Map.of(M, Hazard.FIRE)));
		assertThat(p.points()).isNotEmpty();

		// Intrarea din vest e în holul care arde: nu e bună.
		assertThatThrownBy(() -> RouteFinder.between(graph, new Pt(0, 5), new Pt(10, 8.5), List.of(),
				rooms.hazards(Map.of(HV, Hazard.FIRE)))).isInstanceOf(NoRouteException.class)
			.hasMessageContaining("Intrarea aleasă e într-o zonă cu foc");
		// Spre A se ajunge doar prin holul de vest: dacă arde, nu există drum.
		assertThatThrownBy(() -> RouteFinder.between(graph, new Pt(20, 5), new Pt(3, 8.5), List.of(),
				rooms.hazards(Map.of(HV, Hazard.FIRE)))).isInstanceOf(NoRouteException.class)
			.hasMessageContaining("Focul taie toate drumurile");
	}

	/** Niciun punct de pe rută (eșantionat la 10 cm) nu e în camera dată. */
	private static void assertNotThrough(Route r, long roomId) {
		List<Pt> pts = r.points();
		for (int i = 1; i < pts.size(); i++) {
			Pt a = pts.get(i - 1), b = pts.get(i);
			int steps = Math.max(1, (int) (a.dist(b) / 0.1));
			for (int s = 0; s <= steps; s++) {
				Pt p = new Pt(a.x() + (b.x() - a.x()) * s / steps, a.y() + (b.y() - a.y()) * s / steps);
				assertThat(rooms.roomAt(p)).as("punctul %s al rutei", p).isNotEqualTo(roomId);
			}
		}
	}

}

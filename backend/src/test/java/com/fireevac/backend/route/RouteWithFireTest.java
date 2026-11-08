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

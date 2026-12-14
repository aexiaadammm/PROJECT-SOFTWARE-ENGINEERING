package com.fireevac.backend.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fireevac.backend.route.NavInstructions.HazardRoom;
import com.fireevac.backend.route.NavInstructions.Plan;
import com.fireevac.backend.route.NavInstructions.Side;
import com.fireevac.backend.route.NavInstructions.Step;
import com.fireevac.backend.route.NavInstructions.Turn;
import com.fireevac.backend.route.NavInstructions.Zone;
import com.fireevac.backend.route.RouteFinder.Route;

/** Virajele, reperele și pericolele din instrucțiunile pas cu pas. Axa y e în sus: pozitiv = stânga. */
class NavInstructionsTest {

	/** Plan fără zone și fără uși: doar geometria rutei contează. */
	static final Plan EMPTY = new Plan() {
		@Override
		public Zone zoneAt(Pt p) {
			return null;
		}

		@Override
		public double distanceToDoor(Pt p) {
			return Double.POSITIVE_INFINITY;
		}
	};

	static FloorGeometry corridor;
	static NavGraph graph;
	static RoomMap rooms;

	@BeforeAll
	static void build() {
		corridor = TestPlans.corridorPlan();
		graph = NavGraph.build(corridor);
		rooms = RoomMap.build(corridor, graph);
	}

	static Pt p(double x, double y) {
		return new Pt(x, y);
	}

	// ------------------------------------------------------------ unghiuri

	@Test
	void turnAngleIsPositiveToTheLeftAndNegativeToTheRight() {
		// spre est, apoi spre nord = stânga; spre est, apoi spre sud = dreapta
		assertThat(NavInstructions.turnDegrees(p(0, 0), p(10, 0), p(10, 5))).isCloseTo(90, within(1e-9));
		assertThat(NavInstructions.turnDegrees(p(0, 0), p(10, 0), p(10, -5))).isCloseTo(-90, within(1e-9));
		// spre sud, apoi spre vest = dreapta (ca la ieșirea dintr-o cameră de sus într-un hol)
		assertThat(NavInstructions.turnDegrees(p(3, 8), p(3, 5), p(0, 5))).isCloseTo(-90, within(1e-9));
		assertThat(NavInstructions.turnDegrees(p(0, 0), p(5, 0), p(10, 0))).isCloseTo(0, within(1e-9));
	}

	@Test
	void anglesAreClassifiedLikeAGps() {
		assertThat(NavInstructions.classify(0)).isEqualTo(Turn.STRAIGHT);
		assertThat(NavInstructions.classify(-19)).isEqualTo(Turn.STRAIGHT);
		assertThat(NavInstructions.classify(30)).isEqualTo(Turn.SLIGHT_LEFT);
		assertThat(NavInstructions.classify(-30)).isEqualTo(Turn.SLIGHT_RIGHT);
		assertThat(NavInstructions.classify(90)).isEqualTo(Turn.LEFT);
		assertThat(NavInstructions.classify(-90)).isEqualTo(Turn.RIGHT);
		assertThat(NavInstructions.classify(-149)).isEqualTo(Turn.RIGHT);
		assertThat(NavInstructions.classify(170)).isEqualTo(Turn.U_TURN);
		assertThat(NavInstructions.classify(-180)).isEqualTo(Turn.U_TURN);

		assertThat(NavInstructions.turnDegrees(p(0, 0), p(5, 0), p(0, 0.1))).isGreaterThan(150); // înapoi
	}

	@Test
	void sideIsRelativeToTheWalkingDirection() {
		Pt here = p(5, 5);
		// merg spre est
		assertThat(NavInstructions.side(here, 1, 0, p(15, 5))).isEqualTo(Side.AHEAD);
		assertThat(NavInstructions.side(here, 1, 0, p(5, 9))).isEqualTo(Side.LEFT);
		assertThat(NavInstructions.side(here, 1, 0, p(5, 1))).isEqualTo(Side.RIGHT);
		assertThat(NavInstructions.side(here, 1, 0, p(0, 5))).isEqualTo(Side.BEHIND);
		// merg spre vest: nordul e acum în dreapta
		assertThat(NavInstructions.side(here, -1, 0, p(5, 9))).isEqualTo(Side.RIGHT);
		assertThat(NavInstructions.side(here, 1, 0, p(5.2, 5))).isEqualTo(Side.HERE);
	}

	@Test
	void smallWigglesAreNotTurns() {
		List<Pt> wiggly = List.of(p(0, 0), p(3, 0.1), p(6, -0.1), p(10, 0), p(10, 5));
		assertThat(NavInstructions.simplify(wiggly, NavInstructions.SIMPLIFY_TOLERANCE_M))
			.containsExactly(p(0, 0), p(10, 0), p(10, 5));
	}

	// ------------------------------------------------------------ pași

	@Test
	void lShapedRouteGivesStartTurnLeftAndArrival() {
		List<Step> steps = NavInstructions.build(List.of(p(0, 0), p(10, 0), p(10, 5)), EMPTY, List.of(), "BIROU",
				"Ieșirea 2");

		assertThat(steps).extracting(Step::type).containsExactly("start", "turn-left", "arrive");
		assertThat(steps).extracting(Step::distanceM).containsExactly(10.0, 5.0, 0.0);
		assertThat(steps.get(0).text()).isEqualTo("Pornește din BIROU");
		assertThat(steps.get(1).text()).isEqualTo("Virează la stânga");
		assertThat(steps.get(1).point()).isEqualTo(p(10, 0));
		assertThat(steps.get(2).text()).isEqualTo("Ieșirea 2 — ai ajuns în siguranță");
		assertThat(steps.get(2).landmark()).isEqualTo("Ieșirea 2");
		assertThat(steps).allMatch(s -> s.hazard() == null); // fără foc pe etaj
	}

	@Test
	void twoCloseHalfTurnsBecomeOneTurn() {
		// colț teșit: două viraje de 45° la dreapta, la 0,7 m unul de altul
		List<Step> steps = NavInstructions.build(List.of(p(0, 10), p(10, 10), p(10.5, 9.5), p(10.5, 0)), EMPTY,
				List.of(), null, "Ieșirea 1");
		assertThat(steps).extracting(Step::type).containsExactly("start", "turn-right", "arrive");
	}

	@Test
	void aZigZagThatCancelsOutIsNotATurn() {
		// ocolește un stâlp: stânga, apoi imediat dreapta înapoi pe aceeași direcție
		List<Step> steps = NavInstructions.build(List.of(p(0, 0), p(5, 0), p(5.5, 0.5), p(6, 0.5), p(12, 0.5)),
				EMPTY, List.of(), null, "Ieșirea 1");
		assertThat(steps).extracting(Step::type).containsExactly("start", "arrive");
		assertThat(steps.get(0).distanceM()).isCloseTo(12.2, within(0.3));
	}

	@Test
	void nearestHazardHasDistanceAndSideAndTheWorseOneWinsATie() {
		List<HazardRoom> hazards = List.of(new HazardRoom(7, "M", Hazard.FIRE, List.of(p(15, 0))),
				new HazardRoom(8, "C", Hazard.SMOKE, List.of(p(0, -4))));
		List<Step> steps = NavInstructions.build(List.of(p(0, 0), p(10, 0), p(10, 5)), EMPTY, hazards, "BIROU",
				"Ieșirea 2");

		// la start (spre est): fumul din C e la 4 m în dreapta, mai aproape decât focul
		assertThat(steps.get(0).hazard().room()).isEqualTo("C");
		assertThat(steps.get(0).hazard().side()).isEqualTo(Side.RIGHT);
		assertThat(steps.get(0).hazard().text()).isEqualTo("Fum la 4 m în dreapta (C)");
		// după viraj (spre nord): focul din M e la 5 m, în dreapta
		assertThat(steps.get(1).hazard().state()).isEqualTo(Hazard.FIRE);
		assertThat(steps.get(1).hazard().distanceM()).isEqualTo(5.0);
		assertThat(steps.get(1).hazard().side()).isEqualTo(Side.RIGHT);
	}

	@Test
	void briefZoneFlickersAndSameNamedRoomsAreNotLandmarks() {
		// drept spre est, 12 m: x<4 „BIROU” (id 1), 4..8 „BIROU” (id 2), atingere de 0,5 m a scării la x=6,
		// apoi HOL de la x=8
		Plan plan = new Plan() {
			@Override
			public Zone zoneAt(Pt p) {
				if (p.x() >= 6 && p.x() < 6.5) {
					return new Zone(-1, "SCARĂ", NavInstructions.ZoneKind.STAIR);
				}
				return p.x() < 4 ? Zone.room(1, "BIROU") : p.x() < 8 ? Zone.room(2, "BIROU") : Zone.room(3, "HOL");
			}

			@Override
			public double distanceToDoor(Pt p) {
				return Math.abs(p.x() - 8);
			}
		};
		List<Step> steps = NavInstructions.build(List.of(p(0, 0), p(12, 0)), plan, List.of(), "BIROU", "Ieșirea 1");
		assertThat(steps).extracting(Step::text)
			.containsExactly("Pornește din BIROU", "Ieși pe ușă în HOL și mergi înainte", "Ieșirea 1 — ai ajuns în siguranță");
		assertThat(steps).extracting(Step::distanceM).containsExactly(8.0, 4.0, 0.0);
		assertThat(Zone.room(9, "SCARA+LIFT DE SERVICIU").kind()).isEqualTo(NavInstructions.ZoneKind.STAIR);
	}

	// ------------------------------------------------------------ pe planul de test

	@Test
	void leavingRoomAThroughItsDoorIntoTheWestHall() {
		Route r = RouteFinder.fromRoom(graph, TestPlans.A, List.of());
		Plan plan = NavInstructions.plan(rooms, corridor);
		List<HazardRoom> fireInM = List.of(new HazardRoom(TestPlans.M, "M", Hazard.FIRE, rooms.nodesIn(TestPlans.M)));
		List<Step> steps = NavInstructions.build(r.points(), plan, fireInM, "A", "Ieșirea 1");

		assertThat(steps.get(0).type()).isEqualTo("start");
		assertThat(steps).anySatisfy(s -> {
			assertThat(s.text()).startsWith("Ieși pe ușă în HOL VEST și ");
			assertThat(s.type()).isIn("turn-right", "slight-right");
			assertThat(s.landmark()).isEqualTo("HOL VEST");
		});
		Step last = steps.get(steps.size() - 1);
		assertThat(last.type()).isEqualTo("arrive");
		assertThat(last.text()).isEqualTo("Ieșirea 1 — ai ajuns în siguranță");
		// la ieșirea din vest, cu fața spre vest, camera M (est) e în spate
		assertThat(last.hazard().side()).isEqualTo(Side.BEHIND);
		assertThat(last.hazard().room()).isEqualTo("M");
		// distanțele pașilor acoperă toată ruta
		double sum = steps.stream().mapToDouble(Step::distanceM).sum();
		assertThat(sum).isCloseTo(r.lengthM(), within(0.5));
	}

	@Test
	void walkingThroughTheHallDoorWithoutTurningIsAStraightStep() {
		// din M spre vest: prin ușa D dintre holuri, fără viraj
		Route r = RouteFinder.fromRoom(graph, TestPlans.M, List.of());
		List<Step> steps = NavInstructions.build(r.points(), NavInstructions.plan(rooms, corridor), List.of(), "M",
				"Ieșirea 1");
		assertThat(steps).anySatisfy(s -> {
			assertThat(s.text()).startsWith("Treci pe ușă în HOL VEST");
			assertThat(s.landmark()).isEqualTo("HOL VEST");
		});
		assertThat(steps).anySatisfy(s -> assertThat(s.text()).startsWith("Ieși pe ușă în HOL EST"));
	}

}

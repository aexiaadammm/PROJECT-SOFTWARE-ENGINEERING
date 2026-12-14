package com.fireevac.backend.fire;

import static com.fireevac.backend.route.TestPlans.A;
import static com.fireevac.backend.route.TestPlans.B;
import static com.fireevac.backend.route.TestPlans.C;
import static com.fireevac.backend.route.TestPlans.HE;
import static com.fireevac.backend.route.TestPlans.HV;
import static com.fireevac.backend.route.TestPlans.M;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fireevac.backend.route.FloorGeometry;
import com.fireevac.backend.route.Hazard;
import com.fireevac.backend.route.NavGraph;
import com.fireevac.backend.route.RoomMap;
import com.fireevac.backend.route.TestPlans;

/** Extinderea focului pe planul {@link TestPlans#corridorPlan()}. */
class FireSpreadTest {

	static RoomMap rooms;

	@BeforeAll
	static void build() {
		FloorGeometry g = TestPlans.corridorPlan();
		rooms = RoomMap.build(g, NavGraph.build(g));
	}

	@Test
	void eachRoomGoesSmokeHeatFire() {
		Map<Long, Hazard> levels = new HashMap<>(Map.of(A, Hazard.SMOKE));

		assertThat(step(levels)).containsExactly(Map.entry(A, Hazard.HEAT));
		assertThat(step(levels)).containsExactly(Map.entry(A, Hazard.FIRE));
		// Abia când A arde, fumul trece prin ușă în hol.
		assertThat(step(levels)).containsExactly(Map.entry(HV, Hazard.SMOKE));
	}

	@Test
	void fireSpreadsOnlyThroughDoors() {
		Map<Long, Hazard> levels = new HashMap<>(Map.of(A, Hazard.SMOKE));
		int firstSmokeInM = -1;
		int firstSmokeInHe = -1;
		for (int s = 1; s <= 30; s++) {
			step(levels);
			if (firstSmokeInHe < 0 && levels.containsKey(HE)) {
				firstSmokeInHe = s;
			}
			if (firstSmokeInM < 0 && levels.containsKey(M)) {
				firstSmokeInM = s;
			}
		}

		// A și M au un perete comun, dar nicio ușă: focul ajunge în M doar pe drumul A → HV → HE → M.
		assertThat(firstSmokeInHe).isEqualTo(6);
		assertThat(firstSmokeInM).isEqualTo(9);
		assertThat(levels).containsEntry(A, Hazard.FIRE)
			.containsEntry(HV, Hazard.FIRE)
			.containsEntry(HE, Hazard.FIRE)
			.containsEntry(M, Hazard.FIRE)
			.containsEntry(B, Hazard.FIRE);
		// C nu are uși: nu ia foc niciodată.
		assertThat(levels).doesNotContainKey(C);
	}

	@Test
	void neighboursOfTheFireArePredicted() {
		assertThat(FireSpread.predicted(Map.of(A, Hazard.SMOKE), rooms::neighbours)).containsExactly(HV);
		assertThat(FireSpread.predicted(Map.of(A, Hazard.FIRE, HV, Hazard.SMOKE), rooms::neighbours))
			.containsExactly(HE);
	}

	@Test
	void fullyBurntFloorHasNoMoreChanges() {
		Map<Long, Hazard> levels = new HashMap<>(Map.of(C, Hazard.FIRE));

		assertThat(step(levels)).isEmpty();
	}

	private static Map<Long, Hazard> step(Map<Long, Hazard> levels) {
		Map<Long, Hazard> changes = FireSpread.step(levels, rooms::neighbours);
		levels.putAll(changes);
		return changes;
	}

}

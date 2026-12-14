package com.fireevac.backend.route;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fireevac.backend.building.BuildingService;

/**
 * GET /api/route pe planul de test fixtures/floor-small.json: pereți jos/stânga/dreapta, ieșirea la (4.5, 0) pe
 * peretele de jos, camerele „HOL RECEPTIE” (5, 3) și „BIROU” (2, 6).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// Importul planurilor și simularea sunt acțiuni de administrator (permisiunile: auth/SecurityIntegrationTest).
@WithMockUser(roles = "ADMIN")
@Transactional
class RouteControllerIntegrationTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	BuildingService buildings;

	@Autowired
	ObjectMapper json;

	long floorId;

	long holId;

	@BeforeEach
	void setUp() throws Exception {
		String floorJson = new ClassPathResource("fixtures/floor-small.json").getContentAsString(StandardCharsets.UTF_8);
		long buildingId = buildings.create("Clădire test", 44.0, 26.0).getId();
		String res = mvc
			.perform(post("/api/buildings/{id}/floors/import", buildingId).contentType(MediaType.APPLICATION_JSON)
				.content(floorJson))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		floorId = json.readTree(res).get("id").asLong();

		JsonNode plan = json.readTree(
				mvc.perform(get("/api/floors/{id}", floorId)).andReturn().getResponse().getContentAsString());
		for (JsonNode room : plan.get("rooms")) {
			if (room.get("name").asText().equals("HOL RECEPTIE")) {
				holId = room.get("id").asLong();
			}
		}
	}

	@Test
	void routeFromRoomGoesToTheExit() throws Exception {
		String body = mvc
			.perform(get("/api/route").param("floorId", String.valueOf(floorId)).param("roomId", String.valueOf(holId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.floor_id").value(floorId))
			.andExpect(jsonPath("$.room.id").value(holId))
			.andExpect(jsonPath("$.room.name").value("HOL RECEPTIE"))
			.andExpect(jsonPath("$.exit.number").value(1))
			.andExpect(jsonPath("$.exit.label").value("Ieșirea 1"))
			.andExpect(jsonPath("$.exit.pos[0]").value(4.5))
			.andExpect(jsonPath("$.exit.pos[1]").value(0.0))
			// (5, 3) → (4.5, 0) în linie dreaptă: √(0.25 + 9) ≈ 3.04 m
			.andExpect(jsonPath("$.length_m").value(closeTo(3.0, 0.15)))
			.andExpect(jsonPath("$.points[0][0]").value(5.0))
			.andExpect(jsonPath("$.points[0][1]").value(3.0))
			.andReturn()
			.getResponse()
			.getContentAsString();
		JsonNode points = json.readTree(body).get("points");
		JsonNode last = points.get(points.size() - 1);
		org.assertj.core.api.Assertions.assertThat(last.get(0).asDouble()).isEqualTo(4.5);
		org.assertj.core.api.Assertions.assertThat(last.get(1).asDouble()).isEqualTo(0.0);
	}

	@Test
	void routeFromAnyPoint() throws Exception {
		mvc.perform(get("/api/route").param("floorId", String.valueOf(floorId)).param("x", "8").param("y", "6"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.room").value(nullValue()))
			.andExpect(jsonPath("$.start[0]").value(8.0))
			.andExpect(jsonPath("$.exit.label").value("Ieșirea 1"));
	}

	@Test
	void floorPlanExposesRoomIds() throws Exception {
		mvc.perform(get("/api/floors/{id}", floorId))
			.andExpect(jsonPath("$.rooms[0].id").isNumber())
			.andExpect(jsonPath("$.exits[0].id").isNumber());
	}

	@Test
	void blockedExitGives422() throws Exception {
		mvc.perform(get("/api/route").param("floorId", String.valueOf(floorId))
			.param("roomId", String.valueOf(holId))
			.param("blocked", "4.5,0.5,1"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.detail").value(containsString("ieșirile")));
	}

	@Test
	void missingStartGives400() throws Exception {
		mvc.perform(get("/api/route").param("floorId", String.valueOf(floorId)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value(containsString("roomId")));
	}

	@Test
	void badBlockedZoneGives400() throws Exception {
		mvc.perform(get("/api/route").param("floorId", String.valueOf(floorId)).param("x", "5").param("y", "3")
			.param("blocked", "1,2")).andExpect(status().isBadRequest());
	}

	@Test
	void roomAreasAreServed() throws Exception {
		mvc.perform(get("/api/floors/{id}/room-areas", floorId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.floor_id").value(floorId))
			.andExpect(jsonPath("$.cell_m").value(0.25))
			.andExpect(jsonPath("$.rooms[0].id").isNumber())
			.andExpect(jsonPath("$.rooms[0].rects[0].length()").value(4));
		mvc.perform(get("/api/floors/{id}/room-areas", 999999)).andExpect(status().isNotFound());
	}

	@Test
	void unknownRoomOrFloorGives404() throws Exception {
		mvc.perform(get("/api/route").param("floorId", String.valueOf(floorId)).param("roomId", "999999"))
			.andExpect(status().isNotFound());
		mvc.perform(get("/api/route").param("floorId", "999999").param("x", "1").param("y", "1"))
			.andExpect(status().isNotFound());
	}

}

package com.fireevac.backend.floor;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fireevac.backend.building.BuildingService;

/** Import POST /api/buildings/{id}/floors/import + citire GET /api/floors/{id}, pe H2. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// Importul planurilor și simularea sunt acțiuni de administrator (permisiunile: auth/SecurityIntegrationTest).
@WithMockUser(roles = "ADMIN")
@Transactional
class FloorImportIntegrationTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	BuildingService buildings;

	@Autowired
	ObjectMapper json;

	String floorJson;

	Long buildingId;

	@BeforeEach
	void setUp() throws Exception {
		floorJson = new ClassPathResource("fixtures/floor-small.json").getContentAsString(StandardCharsets.UTF_8);
		buildingId = buildings.create("Clădire test", 44.0, 26.0).getId();
	}

	long importFloor(String body) throws Exception {
		String res = mvc
			.perform(post("/api/buildings/{id}/floors/import", buildingId).contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return json.readTree(res).get("id").asLong();
	}

	@Test
	void importSavesWholeFloorAndReportsCounts() throws Exception {
		mvc.perform(post("/api/buildings/{id}/floors/import", buildingId).contentType(MediaType.APPLICATION_JSON)
			.content(floorJson))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/api/floors/")))
			.andExpect(jsonPath("$.building_id").value(buildingId))
			.andExpect(jsonPath("$.level").value(0))
			.andExpect(jsonPath("$.name").value("parter"))
			.andExpect(jsonPath("$.replaced_existing").value(false))
			.andExpect(jsonPath("$.counts.walls").value(3))
			.andExpect(jsonPath("$.counts.doors").value(1))
			.andExpect(jsonPath("$.counts.stairs").value(2))
			.andExpect(jsonPath("$.counts.rooms").value(2))
			.andExpect(jsonPath("$.counts.exits").value(1))
			.andExpect(jsonPath("$.counts.entrances").value(1))
			.andExpect(jsonPath("$.counts.evacuation_arrows").value(2))
			.andExpect(jsonPath("$.counts.hydrants").value(1))
			.andExpect(jsonPath("$.counts.extinguishers").value(1))
			.andExpect(jsonPath("$.counts.detectors").value(1));
	}

	@Test
	void getReturnsFloorInFloorJsonFormat() throws Exception {
		long id = importFloor(floorJson);

		mvc.perform(get("/api/floors/{id}", id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(id))
			.andExpect(jsonPath("$.building_id").value(buildingId))
			.andExpect(jsonPath("$.name").value("parter"))
			.andExpect(jsonPath("$.title").value("PLAN PARTER"))
			.andExpect(jsonPath("$.source").value("test-sintetic.dxf"))
			.andExpect(jsonPath("$.size_m", contains(10.0, 8.0)))
			.andExpect(jsonPath("$.scale.factor").value(2.0))
			// ordinea elementelor se păstrează
			.andExpect(jsonPath("$.walls", hasSize(3)))
			.andExpect(jsonPath("$.walls[0]", contains(0.0, 0.0, 10.0, 0.0)))
			.andExpect(jsonPath("$.walls[2]", contains(0.0, 8.0, 0.0, 0.0)))
			.andExpect(jsonPath("$.doors[0].hinge", contains(4.0, 0.0)))
			.andExpect(jsonPath("$.doors[0].closed_end", contains(4.9, 0.0)))
			.andExpect(jsonPath("$.doors[0].open_end", contains(4.0, 0.9)))
			.andExpect(jsonPath("$.doors[0].width_m").value(0.9))
			.andExpect(jsonPath("$.doors[0].leaf_found").value(true))
			.andExpect(jsonPath("$.stairs[0].bbox", contains(7.0, 5.0, 9.0, 7.5)))
			.andExpect(jsonPath("$.stairs[0].note_pos", contains(8.0, 6.0)))
			.andExpect(jsonPath("$.stairs[1].note_pos").value(nullValue()))
			.andExpect(jsonPath("$.rooms[0].name").value("HOL RECEPTIE"))
			.andExpect(jsonPath("$.rooms[0].type").value("HOL"))
			.andExpect(jsonPath("$.exits[0].pos", contains(4.5, 0.0)))
			.andExpect(jsonPath("$.entrances[0].block").value("Intrare pompieri"))
			.andExpect(jsonPath("$.evacuation_arrows[0].dir", contains(0.0, -1.0)))
			.andExpect(jsonPath("$.evacuation_arrows[1].dir").value(nullValue()))
			.andExpect(jsonPath("$.hydrants[0].pos", contains(9.5, 1.0)))
			.andExpect(jsonPath("$.extinguishers[0].block").value("Stingător"))
			.andExpect(jsonPath("$.detectors", hasSize(1)));
	}

	@Test
	void floorReadBackCanBeReimported() throws Exception {
		long id = importFloor(floorJson);
		String exported = mvc.perform(get("/api/floors/{id}", id)).andReturn().getResponse().getContentAsString();

		long id2 = importFloor(exported);

		JsonNode a = json.readTree(exported);
		JsonNode b = json.readTree(mvc.perform(get("/api/floors/{id}", id2)).andReturn().getResponse().getContentAsString());
		// Id-urile (etaj, camere, ieșiri...) sunt noi la reimport; restul trebuie să fie identic.
		removeIds(a);
		removeIds(b);
		org.assertj.core.api.Assertions.assertThat(b).isEqualTo(a);
	}

	static void removeIds(JsonNode node) {
		if (node instanceof ObjectNode o) {
			o.remove("id");
		}
		node.forEach(FloorImportIntegrationTest::removeIds);
	}

	@Test
	void reimportSameLevelReplacesFloor() throws Exception {
		long first = importFloor(floorJson);

		mvc.perform(post("/api/buildings/{id}/floors/import", buildingId).contentType(MediaType.APPLICATION_JSON)
			.content(floorJson))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.replaced_existing").value(true))
			.andExpect(jsonPath("$.id").value(not(first)));

		mvc.perform(get("/api/floors/{id}", first)).andExpect(status().isNotFound());
		mvc.perform(get("/api/buildings/{id}", buildingId)).andExpect(jsonPath("$.floors", hasSize(1)));
	}

	@Test
	void importIntoUnknownBuildingIs404() throws Exception {
		mvc.perform(post("/api/buildings/{id}/floors/import", 999_999).contentType(MediaType.APPLICATION_JSON)
			.content(floorJson))
			.andExpect(status().isNotFound());
	}

	@Test
	void invalidFloorJsonIs400() throws Exception {
		ObjectNode badWall = (ObjectNode) json.readTree(floorJson);
		badWall.withArray("walls").addArray().add(1.0).add(2.0).add(3.0); // 3 coordonate în loc de 4
		mvc.perform(post("/api/buildings/{id}/floors/import", buildingId).contentType(MediaType.APPLICATION_JSON)
			.content(badWall.toString()))
			.andExpect(status().isBadRequest());

		ObjectNode noLevel = (ObjectNode) json.readTree(floorJson);
		noLevel.remove("level");
		mvc.perform(post("/api/buildings/{id}/floors/import", buildingId).contentType(MediaType.APPLICATION_JSON)
			.content(noLevel.toString()))
			.andExpect(status().isBadRequest());

		mvc.perform(get("/api/buildings/{id}", buildingId)).andExpect(jsonPath("$.floors", hasSize(0)));
	}

	@Test
	void unknownFloorIs404() throws Exception {
		mvc.perform(get("/api/floors/{id}", 999_999)).andExpect(status().isNotFound());
	}

}

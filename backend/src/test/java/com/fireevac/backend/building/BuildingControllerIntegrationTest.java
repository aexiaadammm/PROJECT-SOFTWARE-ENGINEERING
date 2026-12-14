package com.fireevac.backend.building;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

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

/** GET /api/buildings și GET /api/buildings/{id}, plus documentația OpenAPI. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// Importul planurilor și simularea sunt acțiuni de administrator (permisiunile: auth/SecurityIntegrationTest).
@WithMockUser(roles = "ADMIN")
@Transactional
class BuildingControllerIntegrationTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	BuildingService buildings;

	@Test
	void listAndGetBuildingWithFloors() throws Exception {
		Long id = buildings.create("Clădire test B", 44.43, 26.05).getId();
		String floor = new ClassPathResource("fixtures/floor-small.json").getContentAsString(StandardCharsets.UTF_8);
		mvc.perform(post("/api/buildings/{id}/floors/import", id).contentType(MediaType.APPLICATION_JSON).content(floor))
			.andExpect(status().isCreated());

		mvc.perform(get("/api/buildings"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].name", hasItem("Clădire test B")));

		mvc.perform(get("/api/buildings/{id}", id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(id))
			.andExpect(jsonPath("$.name").value("Clădire test B"))
			.andExpect(jsonPath("$.latitude").value(44.43))
			.andExpect(jsonPath("$.longitude").value(26.05))
			.andExpect(jsonPath("$.floors", hasSize(1)))
			.andExpect(jsonPath("$.floors[0].level").value(0))
			.andExpect(jsonPath("$.floors[0].name").value("parter"))
			.andExpect(jsonPath("$.floors[0].width_m").value(10.0))
			// lista de etaje nu conține planul propriu-zis
			.andExpect(jsonPath("$.floors[0].walls").doesNotExist());
	}

	@Test
	void unknownBuildingIs404() throws Exception {
		mvc.perform(get("/api/buildings/{id}", 999_999))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.detail").value("Clădirea 999999 nu există"));
	}

	@Test
	void openApiDocumentsTheEndpoints() throws Exception {
		mvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paths['/api/buildings'].get").exists())
			.andExpect(jsonPath("$.paths['/api/buildings/{id}'].get").exists())
			.andExpect(jsonPath("$.paths['/api/floors/{id}'].get").exists())
			.andExpect(jsonPath("$.paths['/api/buildings/{buildingId}/floors/import'].post").exists())
			// schema folosește aceleași chei ca floor.json
			.andExpect(jsonPath("$.components.schemas.FloorPlanDto.properties.evacuation_arrows").exists());
	}

}

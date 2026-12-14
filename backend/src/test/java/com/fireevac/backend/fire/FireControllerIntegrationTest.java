package com.fireevac.backend.fire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fireevac.backend.building.BuildingService;
import com.fireevac.backend.fire.FireDtos.FireState;

/**
 * /api/fire/** pe planul fixtures/floor-fire.json (același ca TestPlans.corridorPlan()): holul e împărțit de o ușă
 * în HOL VEST și HOL EST; A dă în HOL VEST, M și B în HOL EST; C nu are uși. Ieșirea 1 e la vest, Ieșirea 2 la est.
 * Pașii focului se rulează manual (în teste, planificatorul are pasul de o oră).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// Importul planurilor și simularea sunt acțiuni de administrator (permisiunile: auth/SecurityIntegrationTest).
@WithMockUser(roles = "ADMIN")
@Transactional
class FireControllerIntegrationTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	BuildingService buildings;

	@Autowired
	ObjectMapper json;

	@Autowired
	FireSimulationService fire;

	@MockitoSpyBean
	SimpMessagingTemplate messaging;

	long floorId;

	final Map<String, Long> rooms = new HashMap<>();

	@BeforeEach
	void setUp() throws Exception {
		String floorJson = new ClassPathResource("fixtures/floor-fire.json").getContentAsString(StandardCharsets.UTF_8);
		long buildingId = buildings.create("Clădire test incendiu", 44.0, 26.0).getId();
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
			rooms.put(room.get("name").asText(), room.get("id").asLong());
		}
	}

	@AfterEach
	void tearDown() {
		fire.reset(floorId);
	}

	@Test
	void startFillsTheRoomWithSmokeAndCreatesVirtualDetectors() throws Exception {
		start("A").andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("RUNNING"))
			.andExpect(jsonPath("$.incident_id").isNumber())
			.andExpect(jsonPath("$.step").value(0))
			.andExpect(room("A", "state", "SMOKE"))
			.andExpect(room("HOL VEST", "predicted", true))
			.andExpect(room("M", "state", "CLEAR"))
			// Planul nu are detectoare: câte unul virtual pe cameră, marcat simulat.
			.andExpect(jsonPath("$.detectors", hasSize(6)))
			.andExpect(jsonPath("$.detectors[*].simulated", everyItem(is(true))))
			.andExpect(jsonPath("$.new_events", hasSize(1)))
			.andExpect(jsonPath("$.new_events[0].type").value("SMOKE"))
			.andExpect(jsonPath("$.new_events[0].room_name").value("A"))
			.andExpect(jsonPath("$.new_events[0].detector_simulated").value(true))
			.andExpect(jsonPath("$.new_events[0].at").isString());

		// Detectoarele virtuale nu apar în plan (planul citit se poate reimporta fără ele).
		mvc.perform(get("/api/floors/{id}", floorId)).andExpect(jsonPath("$.detectors", hasSize(0)));
	}

	@Test
	void everyStepIsSentOnTheFloorTopic() throws Exception {
		start("A");
		fire.step(floorId);

		ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
		verify(messaging, atLeastOnce()).convertAndSend(eq("/topic/floor/" + floorId), sent.capture());
		FireState last = (FireState) sent.getValue();
		assertThat(last.step()).isEqualTo(1);
		assertThat(last.newEvents()).extracting(FireDtos.Event::type).containsExactly("HEAT");
	}

	@Test
	void fireSpreadsThroughDoorsAndEventsAreStoredInOrder() throws Exception {
		long incidentId = incidentId(start("A"));
		for (int i = 0; i < 9; i++) {
			fire.step(floorId);
		}

		mvc.perform(get("/api/fire/state").param("floorId", String.valueOf(floorId)))
			.andExpect(jsonPath("$.step").value(9))
			.andExpect(room("HOL EST", "state", "FIRE"))
			.andExpect(room("M", "state", "SMOKE"))
			// C nu are uși.
			.andExpect(room("C", "state", "CLEAR"))
			.andExpect(room("C", "predicted", false));

		String body = mvc.perform(get("/api/fire/{id}/events", incidentId))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		List<String> sequence = json.readTree(body)
			.findValues("room_name")
			.stream()
			.map(JsonNode::asText)
			.toList();
		List<String> types = json.readTree(body).findValues("type").stream().map(JsonNode::asText).toList();
		assertThat(sequence.subList(0, 7)).containsExactly("A", "A", "A", "HOL VEST", "HOL VEST", "HOL VEST",
				"HOL EST");
		assertThat(types.subList(0, 3)).containsExactly("SMOKE", "HEAT", "FIRE");
		assertThat(sequence).doesNotContain("C");
	}

	@Test
	void routeAvoidsTheRoomOnFire() throws Exception {
		route("M").andExpect(jsonPath("$.exit.label").value("Ieșirea 1"));

		start("HOL VEST");
		route("M").andExpect(jsonPath("$.exit.label").value("Ieșirea 2")); // fum în holul de vest: ocolit
		fire.step(floorId);
		fire.step(floorId);
		route("M").andExpect(jsonPath("$.exit.label").value("Ieșirea 2")); // foc în holul de vest

		// Din A singurul drum e prin holul de vest, care arde.
		route("A").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.detail").value(containsString("Focul")));
	}

	@Test
	void routeStepsNameTheDoorsAndTheNearestSmoke() throws Exception {
		route("A").andExpect(jsonPath("$.steps[*].hazard", everyItem(is((Object) null)))); // fără foc
		start("B"); // fum în B (est)

		JsonNode steps = json.readTree(route("A").andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
			.get("steps");
		JsonNode first = steps.get(0);
		JsonNode last = steps.get(steps.size() - 1);
		assertThat(first.get("type").asText()).isEqualTo("start");
		assertThat(first.get("text").asText()).isEqualTo("Pornește din A");
		assertThat(steps.findValuesAsText("text")).anyMatch(t -> t.startsWith("Ieși pe ușă în HOL VEST și "));
		assertThat(last.get("type").asText()).isEqualTo("arrive");
		assertThat(last.get("text").asText()).isEqualTo("Ieșirea 1 — ai ajuns în siguranță");
		assertThat(last.get("distance_m").asDouble()).isZero();
		assertThat(last.get("point").size()).isEqualTo(2);
		// La ieșirea din vest, cu fața spre vest, fumul din B (est) e în spate.
		JsonNode hazard = last.get("hazard");
		assertThat(hazard.get("room").asText()).isEqualTo("B");
		assertThat(hazard.get("state").asText()).isEqualTo("SMOKE");
		assertThat(hazard.get("direction").asText()).isEqualTo("behind");
		assertThat(hazard.get("text").asText()).startsWith("Fum la ").endsWith(" m în spate (B)");
	}

	@Test
	void afterResetThereIsNoFire() throws Exception {
		long incidentId = incidentId(start("HOL VEST"));
		fire.step(floorId);
		fire.step(floorId);

		mvc.perform(post("/api/fire/reset").contentType(MediaType.APPLICATION_JSON).content(floorBody()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("NONE"))
			.andExpect(jsonPath("$.incident_id").doesNotExist());

		mvc.perform(get("/api/fire/state").param("floorId", String.valueOf(floorId)))
			.andExpect(jsonPath("$.status").value("NONE"))
			.andExpect(jsonPath("$.rooms[*].state", everyItem(is("CLEAR"))))
			.andExpect(jsonPath("$.rooms[*].predicted", everyItem(is(false))));
		assertThat(fire.roomHazards(floorId)).isEmpty();
		assertThat(fire.step(floorId)).isNull();
		route("M").andExpect(jsonPath("$.exit.label").value("Ieșirea 1"));
		route("A").andExpect(status().isOk());
		// Istoricul rămâne pentru replay.
		mvc.perform(get("/api/fire/{id}/events", incidentId)).andExpect(jsonPath("$", hasSize(3)));
		// Și se poate porni un incendiu nou.
		start("B").andExpect(status().isCreated());
	}

	@Test
	void stopFreezesTheFire() throws Exception {
		start("A");
		fire.step(floorId);

		mvc.perform(post("/api/fire/stop").contentType(MediaType.APPLICATION_JSON).content(floorBody()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("STOPPED"))
			.andExpect(room("A", "state", "HEAT"));
		assertThat(fire.step(floorId)).isNull();
		mvc.perform(post("/api/fire/stop").contentType(MediaType.APPLICATION_JSON).content(floorBody()))
			.andExpect(status().isConflict());
	}

	@Test
	void secondFireOnTheSameFloorIsRejected() throws Exception {
		start("A");
		start("B").andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(containsString("arde deja")));
	}

	@Test
	void badRequestsAreRejected() throws Exception {
		mvc.perform(post("/api/fire/start").contentType(MediaType.APPLICATION_JSON)
			.content("{\"floorId\": " + floorId + ", \"roomId\": 999999}")).andExpect(status().isNotFound());
		mvc.perform(post("/api/fire/start").contentType(MediaType.APPLICATION_JSON).content("{\"roomId\": 1}"))
			.andExpect(status().isBadRequest());
		mvc.perform(post("/api/fire/reset").contentType(MediaType.APPLICATION_JSON).content("{\"floorId\": 999999}"))
			.andExpect(status().isNotFound());
		mvc.perform(get("/api/fire/{id}/events", 999999)).andExpect(status().isNotFound());
	}

	/** Câmpul unei camere (după nume) din răspunsul cu starea focului. */
	private ResultMatcher room(String name, String field, Object expected) {
		return result -> {
			JsonNode body = json.readTree(result.getResponse().getContentAsString());
			for (JsonNode r : body.get("rooms")) {
				if (r.get("name").asText().equals(name)) {
					JsonNode v = r.get(field);
					Object actual = v.isBoolean() ? (Object) v.asBoolean() : v.asText();
					assertThat(actual).as("%s.%s", name, field).isEqualTo(expected);
					return;
				}
			}
			throw new AssertionError("Camera " + name + " lipsește din răspuns");
		};
	}

	private ResultActions start(String room) throws Exception {
		return mvc.perform(post("/api/fire/start").contentType(MediaType.APPLICATION_JSON)
			.content("{\"floorId\": " + floorId + ", \"roomId\": " + rooms.get(room) + "}"));
	}

	private ResultActions route(String room) throws Exception {
		return mvc.perform(
				get("/api/route").param("floorId", String.valueOf(floorId)).param("roomId", String.valueOf(rooms.get(room))));
	}

	private String floorBody() {
		return "{\"floorId\": " + floorId + "}";
	}

	private long incidentId(ResultActions res) throws Exception {
		return json.readTree(res.andReturn().getResponse().getContentAsString()).get("incident_id").asLong();
	}

}

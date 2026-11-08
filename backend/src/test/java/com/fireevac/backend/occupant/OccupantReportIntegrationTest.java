package com.fireevac.backend.occupant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fireevac.backend.building.BuildingService;
import com.fireevac.backend.fire.FireSimulationService;
import com.fireevac.backend.occupant.OccupantDtos.OccupantsUpdate;

/**
 * Rapoartele ocupanților pe planul fixtures/floor-fire.json (TestPlans.corridorPlan): holul e împărțit de o ușă în
 * HOL VEST și HOL EST; din M, ruta fără probleme iese pe Ieșirea 1 (vest), prin HOL VEST. Rapoartele se trimit
 * anonim (ocupantul nu are cont); dispeceratul se citește ca pompier.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class OccupantReportIntegrationTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	ObjectMapper json;

	@Autowired
	BuildingService buildings;

	@Autowired
	FireSimulationService fire;

	@MockitoSpyBean
	SimpMessagingTemplate messaging;

	long buildingId;
	long floorId;
	final Map<String, Long> rooms = new HashMap<>();

	final String alice = UUID.randomUUID().toString();
	final String bob = UUID.randomUUID().toString();

	@BeforeEach
	void setUp() throws Exception {
		buildingId = buildings.create("Clădire test ocupanți", 44.0, 26.0).getId();
		String plan = new ClassPathResource("fixtures/floor-fire.json").getContentAsString(StandardCharsets.UTF_8);
		String res = mvc
			.perform(post("/api/buildings/{id}/floors/import", buildingId).with(user("admin").roles("ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content(plan))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		floorId = json.readTree(res).get("id").asLong();
		JsonNode p = json.readTree(mvc.perform(get("/api/floors/{id}", floorId)).andReturn().getResponse().getContentAsString());
		for (JsonNode r : p.get("rooms")) {
			rooms.put(r.get("name").asText(), r.get("id").asLong());
		}
	}

	@AfterEach
	void tearDown() {
		fire.reset(floorId);
	}

	@Test
	void routeBlockedReportChangesTheRouteOfAnotherOccupant() throws Exception {
		route("M").andExpect(jsonPath("$.exit.label").value("Ieșirea 1"));

		// Alice, aflată în holul de vest, raportează drum blocat (fără cont).
		report(alice, "ROUTE_BLOCKED", "HOL VEST", null).andExpect(status().isCreated())
			.andExpect(jsonPath("$.type").value("ROUTE_BLOCKED"))
			.andExpect(jsonPath("$.status").value("UNCONFIRMED"))
			.andExpect(jsonPath("$.room_name").value("HOL VEST"))
			.andExpect(jsonPath("$.session_tag").value(alice.substring(0, 8)))
			.andExpect(jsonPath("$.at").isString());

		// Bob, din M, ocolește acum holul de vest.
		route("M").andExpect(jsonPath("$.exit.label").value("Ieșirea 2"));
		mvc.perform(get("/api/occupants/blocked").param("floorId", String.valueOf(floorId)))
			.andExpect(jsonPath("$.rooms", hasSize(1)))
			.andExpect(jsonPath("$.rooms[0].room_name").value("HOL VEST"))
			.andExpect(jsonPath("$.rooms[0].reports").value(1))
			.andExpect(jsonPath("$.rooms[0].cost_factor").value(OccupantReportService.factor(1)));
		verify(messaging, atLeastOnce()).convertAndSend(eq("/topic/floor/" + floorId + "/reports"),
				org.mockito.ArgumentMatchers.<Object>any());
	}

	@Test
	void blockedReportIsACostNotAWall() throws Exception {
		report(alice, "ROUTE_BLOCKED", "HOL VEST", null);
		report(bob, "ROUTE_BLOCKED", "HOL VEST", null);

		// Din A singurul drum e prin holul de vest: raportul (neconfirmat) nu-l taie.
		route("A").andExpect(status().isOk()).andExpect(jsonPath("$.exit.label").value("Ieșirea 1"));
		mvc.perform(get("/api/occupants/blocked").param("floorId", String.valueOf(floorId)))
			.andExpect(jsonPath("$.rooms[0].reports").value(2));
	}

	@Test
	void safeRemovesTheOccupantFromTheEmergencyList() throws Exception {
		report(alice, "NEED_HELP", "A", "[\"INJURED\", \"REDUCED_MOBILITY\"]").andExpect(status().isCreated());
		report(bob, "NEED_HELP", "M", "[\"TRAPPED\"]").andExpect(status().isCreated());

		occupants().andExpect(jsonPath("$.emergencies", hasSize(2)))
			.andExpect(jsonPath("$.emergencies[0].room_name").value("A"))
			.andExpect(jsonPath("$.emergencies[0].reasons", hasSize(2)))
			.andExpect(jsonPath("$.safe_count").value(0));

		report(alice, "SAFE", null, null).andExpect(status().isCreated());

		occupants().andExpect(jsonPath("$.emergencies", hasSize(1)))
			.andExpect(jsonPath("$.emergencies[0].session_tag").value(bob.substring(0, 8)))
			.andExpect(jsonPath("$.emergencies[0].reasons[0]").value("TRAPPED"))
			.andExpect(jsonPath("$.safe_count").value(1));

		// Fiecare raport ajunge și pe WebSocket la dispecerat.
		ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
		verify(messaging, atLeastOnce()).convertAndSend(eq("/topic/building/" + buildingId + "/occupants"), sent.capture());
		OccupantsUpdate last = (OccupantsUpdate) sent.getValue();
		assertThat(last.report().type()).isEqualTo(OccupantReport.Type.SAFE);
		assertThat(last.emergencies()).hasSize(1);
		assertThat(last.safeCount()).isEqualTo(1);
	}

	@Test
	void helpAgainAfterSafePutsTheOccupantBackOnTheList() throws Exception {
		report(alice, "NEED_HELP", "A", null);
		report(alice, "SAFE", null, null);
		report(alice, "NEED_HELP", "M", "[\"SMOKE_IN_ROOM\"]");

		occupants().andExpect(jsonPath("$.emergencies", hasSize(1)))
			.andExpect(jsonPath("$.emergencies[0].room_name").value("M"))
			.andExpect(jsonPath("$.safe_count").value(0));
	}

	@Test
	void smokeReportsAreListedForDispatch() throws Exception {
		report(alice, "SMOKE_HERE", "HOL EST", null).andExpect(status().isCreated());

		occupants().andExpect(jsonPath("$.hazards", hasSize(1)))
			.andExpect(jsonPath("$.hazards[0].type").value("SMOKE_HERE"))
			.andExpect(jsonPath("$.hazards[0].room_name").value("HOL EST"));
	}

	@Test
	void pointOnThePlanIsResolvedToTheRoom() throws Exception {
		mvc.perform(post("/api/occupants/reports").contentType(MediaType.APPLICATION_JSON)
			.content("{\"sessionId\":\"" + alice + "\",\"floorId\":" + floorId + ",\"x\":1.5,\"y\":5,\"type\":\"ROUTE_BLOCKED\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.room_name").value("HOL VEST"))
			.andExpect(jsonPath("$.pos[0]").value(1.5));
	}

	@Test
	void badReportsAreRejected() throws Exception {
		report("nu-e-uuid", "SAFE", null, null).andExpect(status().isBadRequest());
		report(alice, "NEED_HELP", null, null).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value(containsString("Alege camera")));
		report(alice, "SMOKE_HERE", "A", "[\"INJURED\"]").andExpect(status().isBadRequest());
		report(alice, "PANICA", "A", null).andExpect(status().isBadRequest());
		mvc.perform(post("/api/occupants/reports").contentType(MediaType.APPLICATION_JSON)
			.content("{\"sessionId\":\"" + alice + "\",\"floorId\":" + floorId + ",\"x\":50,\"y\":50,\"type\":\"ROUTE_BLOCKED\"}"))
			.andExpect(status().isUnprocessableEntity());
		mvc.perform(post("/api/occupants/reports").contentType(MediaType.APPLICATION_JSON)
			.content("{\"sessionId\":\"" + alice + "\",\"floorId\":999999,\"type\":\"SAFE\"}"))
			.andExpect(status().isNotFound());
	}

	@Test
	void tooManyReportsFromOneSessionAreThrottled() throws Exception {
		for (int i = 0; i < OccupantReportService.MAX_REPORTS_PER_MINUTE; i++) {
			report(alice, "SAFE", null, null).andExpect(status().isCreated());
		}
		report(alice, "SAFE", null, null).andExpect(status().isTooManyRequests());
		report(bob, "SAFE", null, null).andExpect(status().isCreated());
	}

	@Test
	void eachOccupantHasAStatusAndLastKnownPlace() throws Exception {
		String carol = UUID.randomUUID().toString();
		report(alice, "NEED_HELP", "A", "[\"TRAPPED\"]");
		report(bob, "NEED_HELP", "M", null);
		report(bob, "SAFE", null, null);
		report(carol, "SMOKE_HERE", "HOL EST", null);

		String body = occupants().andReturn().getResponse().getContentAsString();
		Map<String, JsonNode> byTag = new HashMap<>();
		for (JsonNode o : json.readTree(body).get("occupants")) {
			byTag.put(o.get("session_tag").asText(), o);
		}
		assertThat(byTag).hasSize(3);
		JsonNode a = byTag.get(alice.substring(0, 8));
		assertThat(a.get("status").asText()).isEqualTo("NEED_HELP");
		assertThat(a.get("room_name").asText()).isEqualTo("A");
		assertThat(a.get("reasons").get(0).asText()).isEqualTo("TRAPPED");
		assertThat(a.get("pos").get(0).asDouble()).isEqualTo(3.0);
		// Bob a anunțat „în siguranță” fără loc: rămâne locul cunoscut din cererea de ajutor.
		JsonNode b = byTag.get(bob.substring(0, 8));
		assertThat(b.get("status").asText()).isEqualTo("SAFE");
		assertThat(b.get("room_name").asText()).isEqualTo("M");
		assertThat(b.get("reasons")).isEmpty();
		JsonNode c = byTag.get(carol.substring(0, 8));
		assertThat(c.get("status").asText()).isEqualTo("UNKNOWN");
		assertThat(c.get("room_name").asText()).isEqualTo("HOL EST");
	}

	@Test
	void rescueRouteFromAnEntryToAPersonAvoidsTheFire() throws Exception {
		JsonNode plan = json.readTree(mvc.perform(get("/api/floors/{id}", floorId)).andReturn().getResponse().getContentAsString());
		long east = plan.get("exits").get(1).get("id").asLong();
		long west = plan.get("exits").get(0).get("id").asLong();
		var asAdmin = user("admin").roles("ADMIN");
		mvc.perform(post("/api/fire/start").with(asAdmin)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"floorId\":" + floorId + ",\"roomId\":" + rooms.get("HOL VEST") + "}")).andExpect(status().isCreated());
		fire.step(floorId);
		fire.step(floorId); // holul de vest arde

		mvc.perform(rescue("EXIT", east, 10, 8.5).with(user("ff").roles("FIREFIGHTER")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.entry.label").value("Ieșirea 2"))
			.andExpect(jsonPath("$.entry.kind").value("EXIT"))
			.andExpect(jsonPath("$.points[0][0]").value(20.0))
			.andExpect(jsonPath("$.target[0]").value(10.0))
			.andExpect(jsonPath("$.length_m").isNumber());
		mvc.perform(rescue("EXIT", west, 10, 8.5).with(user("ff").roles("FIREFIGHTER")))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.detail").value(containsString("zonă cu foc")));
		mvc.perform(rescue("ENTRANCE", 999999, 10, 8.5).with(user("ff").roles("FIREFIGHTER"))).andExpect(status().isNotFound());
		mvc.perform(rescue("EXIT", east, 10, 8.5)).andExpect(status().isUnauthorized());
		mvc.perform(rescue("EXIT", east, 10, 8.5).with(user("o").roles("OCCUPANT"))).andExpect(status().isForbidden());
	}

	@Test
	void incidentsAreListedForReplay() throws Exception {
		var asAdmin = user("admin").roles("ADMIN");
		mvc.perform(post("/api/fire/start").with(asAdmin)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"floorId\":" + floorId + ",\"roomId\":" + rooms.get("A") + "}"));

		mvc.perform(get("/api/fire/incidents").param("floorId", String.valueOf(floorId)).with(user("ff").roles("FIREFIGHTER")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].origin_room").value("A"))
			.andExpect(jsonPath("$[0].status").value("RUNNING"));
		mvc.perform(get("/api/fire/incidents").param("floorId", String.valueOf(floorId))).andExpect(status().isUnauthorized());
	}

	@Test
	void roomAreasListTheNeighbours() throws Exception {
		String body = mvc.perform(get("/api/floors/{id}/room-areas", floorId)).andReturn().getResponse().getContentAsString();
		Map<Long, JsonNode> byId = new HashMap<>();
		for (JsonNode r : json.readTree(body).get("rooms")) {
			byId.put(r.get("id").asLong(), r.get("neighbours"));
		}
		assertThat(byId.get(rooms.get("A")).toString()).isEqualTo("[" + rooms.get("HOL VEST") + "]");
		assertThat(byId.get(rooms.get("C"))).isEmpty();
	}

	@Test
	void dispatchListIsForStaffOnly() throws Exception {
		mvc.perform(get("/api/dispatch/buildings/{id}/occupants", buildingId)).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/dispatch/buildings/{id}/occupants", buildingId).with(user("o").roles("OCCUPANT")))
			.andExpect(status().isForbidden());
	}

	@Test
	void resettingTheSimulationClosesTheReports() throws Exception {
		report(alice, "NEED_HELP", "A", null);
		report(bob, "ROUTE_BLOCKED", "HOL VEST", null);

		fire.reset(floorId);

		occupants().andExpect(jsonPath("$.emergencies", hasSize(0))).andExpect(jsonPath("$.hazards", hasSize(0)));
		mvc.perform(get("/api/occupants/blocked").param("floorId", String.valueOf(floorId)))
			.andExpect(jsonPath("$.rooms", hasSize(0)));
		route("M").andExpect(jsonPath("$.exit.label").value("Ieșirea 1"));
	}

	private ResultActions report(String session, String type, String room, String reasons) throws Exception {
		StringBuilder body = new StringBuilder("{\"sessionId\":\"" + session + "\",\"floorId\":" + floorId + ",\"type\":\""
				+ type + "\"");
		if (room != null) {
			body.append(",\"roomId\":").append(rooms.get(room));
		}
		if (reasons != null) {
			body.append(",\"reasons\":").append(reasons);
		}
		body.append('}');
		return mvc.perform(post("/api/occupants/reports").contentType(MediaType.APPLICATION_JSON).content(body.toString()));
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder rescue(String kind, long id, double x,
			double y) {
		return get("/api/dispatch/route").param("floorId", String.valueOf(floorId))
			.param("entryKind", kind)
			.param("entryId", String.valueOf(id))
			.param("x", String.valueOf(x))
			.param("y", String.valueOf(y));
	}

	private ResultActions route(String room) throws Exception {
		return mvc.perform(
				get("/api/route").param("floorId", String.valueOf(floorId)).param("roomId", String.valueOf(rooms.get(room))));
	}

	private ResultActions occupants() throws Exception {
		return mvc.perform(get("/api/dispatch/buildings/{id}/occupants", buildingId).with(user("ff").roles("FIREFIGHTER")));
	}

}

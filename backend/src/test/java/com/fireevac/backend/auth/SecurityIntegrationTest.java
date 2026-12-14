package com.fireevac.backend.auth;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fireevac.backend.building.BuildingService;
import com.fireevac.backend.fire.FireSimulationService;

/**
 * Permisiunile pe roluri, cu tokenuri reale obținute prin POST /api/auth/login (codurile sunt citite din
 * configurare, ca testul să meargă și cu un application-local.properties propriu).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SecurityIntegrationTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	ObjectMapper json;

	@Autowired
	BuildingService buildings;

	@Autowired
	FireSimulationService fire;

	@Autowired
	TokenService tokens;

	@Value("${fireevac.auth.firefighter-code}")
	String firefighterCode;

	@Value("${fireevac.auth.admin-code}")
	String adminCode;

	String occupant;
	String firefighter;
	String admin;
	long floorId;
	long roomId;

	@BeforeEach
	void setUp() throws Exception {
		occupant = login("OCCUPANT", null);
		firefighter = login("FIREFIGHTER", firefighterCode);
		admin = login("ADMIN", adminCode);

		long buildingId = buildings.create("Clădire test roluri", 44.0, 26.0).getId();
		String plan = new ClassPathResource("fixtures/floor-fire.json").getContentAsString(StandardCharsets.UTF_8);
		String res = mvc
			.perform(as(admin, post("/api/buildings/{id}/floors/import", buildingId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(plan)))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		floorId = json.readTree(res).get("id").asLong();
		JsonNode p = json.readTree(mvc.perform(get("/api/floors/{id}", floorId)).andReturn().getResponse().getContentAsString());
		roomId = p.get("rooms").get(0).get("id").asLong();
	}

	@AfterEach
	void tearDown() {
		fire.reset(floorId);
	}

	// --- intrarea în rol ---

	@Test
	void occupantEntersWithoutCode() throws Exception {
		mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"OCCUPANT\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("OCCUPANT"))
			.andExpect(jsonPath("$.label").value("Ocupant"))
			.andExpect(jsonPath("$.token").isString())
			.andExpect(jsonPath("$.expires_at").isString());
	}

	@Test
	void wrongOrMissingCodeIsRejected() throws Exception {
		loginRequest("FIREFIGHTER", "gresit").andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.detail").value("Cod greșit pentru Pompier."));
		loginRequest("ADMIN", firefighterCode).andExpect(status().isUnauthorized());
		loginRequest("ADMIN", null).andExpect(status().isUnauthorized());
		loginRequest("CHEF", "x").andExpect(status().isBadRequest());
	}

	@Test
	void meReturnsTheRoleOfTheToken() throws Exception {
		mvc.perform(as(firefighter, get("/api/auth/me"))).andExpect(jsonPath("$.role").value("FIREFIGHTER"));
		mvc.perform(as(admin, get("/api/auth/me"))).andExpect(jsonPath("$.role").value("ADMIN"));
		mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
	}

	// --- ce e public ---

	@Test
	void occupantPagesNeedNoLogin() throws Exception {
		mvc.perform(get("/api/buildings")).andExpect(status().isOk());
		mvc.perform(get("/api/floors/{id}", floorId)).andExpect(status().isOk());
		mvc.perform(get("/api/floors/{id}/room-areas", floorId)).andExpect(status().isOk());
		mvc.perform(get("/api/route").param("floorId", String.valueOf(floorId)).param("roomId", String.valueOf(roomId)))
			.andExpect(status().isOk());
		mvc.perform(get("/api/fire/state").param("floorId", String.valueOf(floorId))).andExpect(status().isOk());
		mvc.perform(get("/api/health")).andExpect(status().isOk());
	}

	// --- simularea: doar adminul ---

	@Test
	void simulationIsForAdminOnly() throws Exception {
		for (String path : new String[] { "/api/fire/start", "/api/fire/stop", "/api/fire/reset" }) {
			String body = path.endsWith("start") ? startBody() : floorBody();
			mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isUnauthorized());
			mvc.perform(as(occupant, post(path).contentType(MediaType.APPLICATION_JSON).content(body)))
				.andExpect(status().isForbidden());
			mvc.perform(as(firefighter, post(path).contentType(MediaType.APPLICATION_JSON).content(body)))
				.andExpect(status().isForbidden());
		}
		mvc.perform(as(admin, post("/api/fire/start").contentType(MediaType.APPLICATION_JSON).content(startBody())))
			.andExpect(status().isCreated());
		mvc.perform(as(admin, post("/api/fire/stop").contentType(MediaType.APPLICATION_JSON).content(floorBody())))
			.andExpect(status().isOk());
		mvc.perform(as(admin, post("/api/fire/reset").contentType(MediaType.APPLICATION_JSON).content(floorBody())))
			.andExpect(status().isOk());
	}

	@Test
	void deniedRequestsExplainWhatIsNeeded() throws Exception {
		mvc.perform(post("/api/fire/start").contentType(MediaType.APPLICATION_JSON).content(startBody()))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentTypeCompatibleWith("application/problem+json"))
			.andExpect(jsonPath("$.detail").value(containsString("Administrator")));
		mvc.perform(as(firefighter, post("/api/fire/start").contentType(MediaType.APPLICATION_JSON).content(startBody())))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.detail").value("Rolul Pompier nu are acces aici; e nevoie de rolul Administrator."));
	}

	@Test
	void importIsForAdminOnly() throws Exception {
		long buildingId = buildings.create("Altă clădire", 44.0, 26.0).getId();
		String plan = new ClassPathResource("fixtures/floor-small.json").getContentAsString(StandardCharsets.UTF_8);
		mvc.perform(as(firefighter, post("/api/buildings/{id}/floors/import", buildingId)
			.contentType(MediaType.APPLICATION_JSON)
			.content(plan))).andExpect(status().isForbidden());
		mvc.perform(post("/api/buildings/{id}/floors/import", buildingId).contentType(MediaType.APPLICATION_JSON)
			.content(plan)).andExpect(status().isUnauthorized());
	}

	// --- dispeceratul: pompierul și adminul ---

	@Test
	void dispatchIsForFirefighterAndAdmin() throws Exception {
		mvc.perform(get("/api/dispatch/overview")).andExpect(status().isUnauthorized());
		mvc.perform(as(occupant, get("/api/dispatch/overview"))).andExpect(status().isForbidden());
		mvc.perform(as(firefighter, get("/api/dispatch/overview"))).andExpect(status().isOk());
		mvc.perform(as(admin, get("/api/dispatch/overview"))).andExpect(status().isOk());
	}

	@Test
	void dispatchShowsTheActiveFire() throws Exception {
		String started = mvc
			.perform(as(admin, post("/api/fire/start").contentType(MediaType.APPLICATION_JSON).content(startBody())))
			.andReturn()
			.getResponse()
			.getContentAsString();
		long incidentId = json.readTree(started).get("incident_id").asLong();

		String overview = mvc.perform(as(firefighter, get("/api/dispatch/overview")))
			.andReturn()
			.getResponse()
			.getContentAsString();
		JsonNode thisFloor = null;
		for (JsonNode f : json.readTree(overview).get("fires")) {
			if (f.get("floor_id").asLong() == floorId) {
				thisFloor = f;
			}
		}
		org.assertj.core.api.Assertions.assertThat(thisFloor).isNotNull();
		org.assertj.core.api.Assertions.assertThat(thisFloor.get("status").asText()).isEqualTo("RUNNING");
		org.assertj.core.api.Assertions.assertThat(thisFloor.get("affected_rooms").asInt()).isEqualTo(1);
		mvc.perform(get("/api/fire/{id}/events", incidentId)).andExpect(status().isUnauthorized());
		mvc.perform(as(occupant, get("/api/fire/{id}/events", incidentId))).andExpect(status().isForbidden());
		mvc.perform(as(firefighter, get("/api/fire/{id}/events", incidentId))).andExpect(status().isOk());
	}

	// --- tokenuri ---

	@Test
	void forgedOrBrokenTokensGiveNoAccess() throws Exception {
		// Rolul schimbat în token fără a schimba semnătura.
		String forged = firefighter.replaceFirst("^FIREFIGHTER", "ADMIN");
		mvc.perform(as(forged, post("/api/fire/start").contentType(MediaType.APPLICATION_JSON).content(startBody())))
			.andExpect(status().isUnauthorized());
		mvc.perform(as("nu-e-un-token", get("/api/dispatch/overview"))).andExpect(status().isUnauthorized());
		// Endpoint-urile publice merg și cu un token stricat (cererea e tratată ca anonimă).
		mvc.perform(as("nu-e-un-token", get("/api/buildings"))).andExpect(status().isOk());
	}

	private String login(String role, String code) throws Exception {
		String body = loginRequest(role, code).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return json.readTree(body).get("token").asText();
	}

	private ResultActions loginRequest(String role, String code) throws Exception {
		String body = code == null ? "{\"role\":\"" + role + "\"}"
				: "{\"role\":\"" + role + "\",\"code\":" + json.writeValueAsString(code) + "}";
		return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder req) {
		return req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
	}

	private String startBody() {
		return "{\"floorId\": " + floorId + ", \"roomId\": " + roomId + "}";
	}

	private String floorBody() {
		return "{\"floorId\": " + floorId + "}";
	}

}

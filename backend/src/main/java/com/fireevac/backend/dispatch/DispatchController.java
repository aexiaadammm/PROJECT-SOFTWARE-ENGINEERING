package com.fireevac.backend.dispatch;

import java.time.Instant;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fireevac.backend.fire.FireDtos.FireState;
import com.fireevac.backend.fire.FireSimulationService;
import com.fireevac.backend.occupant.OccupantDtos.OccupantsUpdate;
import com.fireevac.backend.occupant.OccupantReportService;
import com.fireevac.backend.route.RescueRouteDto;
import com.fireevac.backend.route.RouteService;
import com.fireevac.backend.route.RouteService.EntryKind;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Dispeceratul pompierilor (doar FIREFIGHTER și ADMIN, vezi SecurityConfig). Se completează la pasul următor. */
@RestController
@RequestMapping("/api/dispatch")
@Tag(name = "Dispecerat", description = "Pentru pompieri și administratori")
public class DispatchController {

	/** Un etaj cu incendiu (simulat), pe scurt. */
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record ActiveFire(long floorId, Long incidentId, String status, int step, List<String> burningRooms,
			int affectedRooms) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Overview(Instant at, List<ActiveFire> fires) {
	}

	private final FireSimulationService fire;
	private final OccupantReportService occupants;
	private final RouteService routes;

	public DispatchController(FireSimulationService fire, OccupantReportService occupants, RouteService routes) {
		this.fire = fire;
		this.occupants = occupants;
		this.routes = routes;
	}

	@GetMapping("/route")
	@Operation(summary = "Ruta cea mai sigură de la o intrare (sau ieșire) până la un punct (persoana care cere ajutor)",
			description = "Evită camerele cu foc, ocolește fumul și holurile raportate ca blocate. 422 dacă nu există drum.")
	public RescueRouteDto route(@RequestParam long floorId, @RequestParam EntryKind entryKind, @RequestParam long entryId,
			@RequestParam double x, @RequestParam double y) {
		return routes.rescue(floorId, entryKind, entryId, x, y);
	}

	@GetMapping("/buildings/{buildingId}/occupants")
	@Operation(summary = "Ocupanții clădirii: urgențe, câți sunt în siguranță, fum și drumuri blocate raportate",
			description = "Aceeași formă ca mesajele de pe /topic/building/{id}/occupants. Rapoartele sunt neconfirmate.")
	public OccupantsUpdate occupants(@PathVariable long buildingId) {
		return occupants.occupants(buildingId);
	}

	@GetMapping("/overview")
	@Operation(summary = "Etajele cu incendiu în desfășurare (simulat)")
	public Overview overview() {
		List<ActiveFire> fires = fire.activeFires().stream().map(DispatchController::summary).toList();
		return new Overview(Instant.now(), fires);
	}

	private static ActiveFire summary(FireState s) {
		List<String> burning = s.rooms().stream().filter(r -> "FIRE".equals(r.state())).map(r -> r.name()).toList();
		int affected = (int) s.rooms().stream().filter(r -> !"CLEAR".equals(r.state())).count();
		return new ActiveFire(s.floorId(), s.incidentId(), s.status(), s.step(), burning, affected);
	}

}

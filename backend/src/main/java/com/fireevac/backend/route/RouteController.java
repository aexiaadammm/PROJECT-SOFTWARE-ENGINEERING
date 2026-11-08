package com.fireevac.backend.route;

import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api")
@Tag(name = "Rute de evacuare")
public class RouteController {

	private final RouteService service;

	public RouteController(RouteService service) {
		this.service = service;
	}

	@GetMapping("/route")
	@Operation(summary = "Ruta cea mai scurtă până la cea mai apropiată ieșire",
			description = "Pornește dintr-o cameră (roomId) sau dintr-un punct oarecare de pe plan (x, y, în metri). "
					+ "422 dacă nu există drum (punct pe perete / în afara clădirii, sau toate drumurile blocate).")
	public RouteDto route(@RequestParam long floorId,
			@RequestParam(required = false) @Parameter(description = "Id-ul camerei, din GET /api/floors/{id}") Long roomId,
			@RequestParam(required = false) @Parameter(description = "x în metri") Double x,
			@RequestParam(required = false) @Parameter(description = "y în metri") Double y,
			@RequestParam(required = false) @Parameter(
					description = "Zone blocate (simulate), fiecare „x,y,raza” în metri; parametrul se poate repeta",
					example = "12.5,8,1.5") List<String> blocked) {
		List<BlockedZone> zones = parseZones(blocked);
		if (roomId != null && (x != null || y != null)) {
			throw badRequest("Dă fie roomId, fie x și y, nu pe amândouă.");
		}
		if (roomId != null) {
			return service.fromRoom(floorId, roomId, zones);
		}
		if (x == null || y == null) {
			throw badRequest("Lipsește punctul de plecare: roomId sau x și y.");
		}
		return service.fromPoint(floorId, x, y, zones);
	}

	private static List<BlockedZone> parseZones(List<String> raw) {
		List<BlockedZone> zones = new ArrayList<>();
		if (raw == null) {
			return zones;
		}
		// Spring desparte deja valorile după virgulă când parametrul e o listă: „1,2,3” devine [1, 2, 3].
		// Acceptăm deci și forma separată (triplete consecutive), și forma „x,y,r” per element.
		List<String> parts = new ArrayList<>();
		for (String r : raw) {
			for (String p : r.split("[,;]")) {
				if (!p.isBlank()) {
					parts.add(p.trim());
				}
			}
		}
		if (parts.size() % 3 != 0) {
			throw badRequest("Fiecare zonă blocată trebuie dată ca x,y,raza.");
		}
		try {
			for (int i = 0; i < parts.size(); i += 3) {
				zones.add(BlockedZone.circle(Double.parseDouble(parts.get(i)), Double.parseDouble(parts.get(i + 1)),
						Double.parseDouble(parts.get(i + 2))));
			}
		}
		catch (IllegalArgumentException e) {
			throw badRequest("Zonă blocată invalidă: " + e.getMessage());
		}
		return zones;
	}

	private static ResponseStatusException badRequest(String msg) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
	}

}

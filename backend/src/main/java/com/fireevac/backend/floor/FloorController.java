package com.fireevac.backend.floor;

import java.net.URI;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api")
@Tag(name = "Etaje")
public class FloorController {

	private final FloorService service;

	public FloorController(FloorService service) {
		this.service = service;
	}

	@PostMapping("/buildings/{buildingId}/floors/import")
	@Operation(summary = "Importă un etaj din floor.json",
			description = "Corpul e conținutul unui fișier data/<clădire>/<etaj>/floor.json generat de "
					+ "tools/dxf_to_floor.py. Dacă clădirea are deja un etaj cu același nivel, acesta e înlocuit.")
	public ResponseEntity<FloorImportResultDto> importFloor(@PathVariable Long buildingId,
			@Valid @RequestBody FloorPlanDto plan) {
		FloorImportResultDto result = service.importFloor(buildingId, plan);
		return ResponseEntity.created(URI.create("/api/floors/" + result.id())).body(result);
	}

	@GetMapping("/floors/{id}")
	@Operation(summary = "Tot etajul (pereți, uși, scări, camere, ieșiri, simboluri), în formatul floor.json")
	public FloorPlanDto get(@PathVariable Long id) {
		return service.getPlan(id);
	}

}

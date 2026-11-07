package com.fireevac.backend.building;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/buildings")
@Tag(name = "Clădiri")
public class BuildingController {

	private final BuildingService service;

	public BuildingController(BuildingService service) {
		this.service = service;
	}

	@GetMapping
	@Operation(summary = "Toate clădirile, cu etajele lor")
	public List<BuildingDto> list() {
		return service.findAll();
	}

	@GetMapping("/{id}")
	@Operation(summary = "O clădire, cu etajele ei")
	public BuildingDto get(@PathVariable Long id) {
		return service.findById(id);
	}

}

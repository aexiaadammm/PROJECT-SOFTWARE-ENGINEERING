package com.fireevac.backend.occupant;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fireevac.backend.occupant.OccupantDtos.BlockedRooms;
import com.fireevac.backend.occupant.OccupantDtos.ReportRequest;
import com.fireevac.backend.occupant.OccupantDtos.ReportView;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/occupants")
@Tag(name = "Ocupanți", description = "Rapoarte anonime (fără date personale), neconfirmate")
public class OccupantController {

	private final OccupantReportService service;

	public OccupantController(OccupantReportService service) {
		this.service = service;
	}

	@PostMapping("/reports")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Trimite un raport: SAFE, NEED_HELP (cu motive), SMOKE_HERE sau ROUTE_BLOCKED",
			description = "Public (ocupantul nu are cont). Locul: roomId sau x/y. 429 la prea multe rapoarte pe minut.")
	public ReportView report(@Valid @RequestBody ReportRequest req) {
		return service.submit(req);
	}

	@GetMapping("/blocked")
	@Operation(summary = "Holurile raportate ca blocate pe un etaj (cresc costul rutei)")
	public BlockedRooms blocked(@RequestParam long floorId) {
		return service.blocked(floorId);
	}

}

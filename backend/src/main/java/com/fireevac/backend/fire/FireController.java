package com.fireevac.backend.fire;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fireevac.backend.fire.FireDtos.FireState;
import com.fireevac.backend.fire.FireDtos.FloorRequest;
import com.fireevac.backend.fire.FireDtos.StartRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/fire")
@Tag(name = "Incendiu simulat", description = "DEMO: focul și detectoarele sunt simulate, nu sunt date reale")
public class FireController {

	private final FireSimulationService service;

	public FireController(FireSimulationService service) {
		this.service = service;
	}

	@PostMapping("/start")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Pornește un incendiu simulat într-o cameră",
			description = "Camera începe cu fum; la fiecare fireevac.fire.step-seconds secunde focul avansează "
					+ "(fum → căldură → foc) și se extinde prin uși la camerele vecine. Starea se trimite pe "
					+ "WebSocket (STOMP, /ws) la /topic/floor/{floorId}. 409 dacă pe etaj arde deja un incendiu.")
	public FireState start(@Valid @RequestBody StartRequest req) {
		return service.start(req.floorId(), req.roomId());
	}

	@PostMapping("/stop")
	@Operation(summary = "Oprește extinderea focului; camerele rămân în starea curentă",
			description = "409 dacă pe etaj nu arde nimic.")
	public FireState stop(@Valid @RequestBody FloorRequest req) {
		return service.stop(req.floorId());
	}

	@PostMapping("/reset")
	@Operation(summary = "Șterge focul de pe etaj", description = "Evenimentele rămân salvate pentru replay.")
	public FireState reset(@Valid @RequestBody FloorRequest req) {
		return service.reset(req.floorId());
	}

	@GetMapping("/state")
	@Operation(summary = "Starea curentă a focului pe un etaj (aceeași formă ca mesajele WebSocket)")
	public FireState state(@RequestParam long floorId) {
		return service.state(floorId);
	}

	@GetMapping("/incidents")
	@Operation(summary = "Ultimele incendii (simulate) de pe un etaj, cele mai noi primele (pentru replay)")
	public List<FireDtos.Incident> incidents(@RequestParam long floorId) {
		return service.incidents(floorId);
	}

	@GetMapping("/{incidentId}/events")
	@Operation(summary = "Toate evenimentele unui incendiu, în ordine (pentru replay)")
	public List<FireDtos.Event> events(@PathVariable long incidentId) {
		return service.events(incidentId);
	}

}

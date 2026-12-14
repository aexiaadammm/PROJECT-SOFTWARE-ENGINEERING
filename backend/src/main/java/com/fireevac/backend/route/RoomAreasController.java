package com.fireevac.backend.route;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "Rute de evacuare")
public class RoomAreasController {

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record RoomAreas(Long floorId, double cellM, List<RoomArea> rooms) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record RoomArea(long id,
			@Schema(description = "Dreptunghiuri [x, y, lățime, înălțime] în metri; y = latura de jos") List<List<Double>> rects,
			@Schema(description = "Camerele vecine (prin ușă sau fără perete între ele): pe aici se extinde focul") List<Long> neighbours) {
	}

	private final NavGraphCache graphs;

	public RoomAreasController(NavGraphCache graphs) {
		this.graphs = graphs;
	}

	@GetMapping("/api/floors/{floorId}/room-areas")
	@Operation(summary = "Suprafața dedusă a fiecărei camere (planul are doar etichete)",
			description = "Spațiul liber din jurul etichetei, mărginit de pereți și uși, ca dreptunghiuri. "
					+ "Folosit pentru a colora camerele după starea focului simulat.")
	public RoomAreas areas(@PathVariable long floorId) {
		RoomMap map = graphs.get(floorId).rooms();
		List<RoomArea> rooms = map.areas()
			.entrySet()
			.stream()
			.map(e -> new RoomArea(e.getKey(),
					e.getValue().stream().map(r -> List.of(r3(r[0]), r3(r[1]), r3(r[2]), r3(r[3]))).toList(),
					List.copyOf(map.neighbours(e.getKey()))))
			.toList();
		return new RoomAreas(floorId, NavGraph.STEP, rooms);
	}

	private static double r3(double v) {
		return Math.round(v * 1000) / 1000.0;
	}

}

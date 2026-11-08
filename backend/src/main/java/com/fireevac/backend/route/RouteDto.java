package com.fireevac.backend.route;

import java.util.List;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import io.swagger.v3.oas.annotations.media.Schema;

/** Ruta de evacuare de pe un etaj. Coordonatele sunt în metri, ca în planul etajului. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@Schema(description = "Ruta cea mai scurtă de la punctul de plecare la cea mai apropiată ieșire")
public record RouteDto(Long floorId,
		@Schema(description = "Punctul de plecare [x, y]") List<Double> start,
		@Schema(description = "Camera de plecare (null dacă s-a pornit dintr-un punct oarecare)") RoomRef room,
		ExitRef exit,
		@Schema(example = "23.4", description = "Lungimea rutei, în metri") double lengthM,
		@Schema(description = "Punctele rutei [[x, y], ...], de la start la ieșire") List<List<Double>> points) {

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record RoomRef(long id, String name) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record ExitRef(long id, @Schema(example = "1", description = "Numărul ieșirii pe etaj, de la 1") int number,
			@Schema(example = "Ieșirea 1") String label, String block, List<Double> pos) {
	}

	static List<Double> xy(Pt p) {
		return List.of(round(p.x()), round(p.y()));
	}

	static double round(double v) {
		return Math.round(v * 100) / 100.0;
	}

}

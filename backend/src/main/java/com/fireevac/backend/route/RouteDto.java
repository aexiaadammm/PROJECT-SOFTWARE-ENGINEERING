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
		@Schema(description = "Punctele rutei [[x, y], ...], de la start la ieșire") List<List<Double>> points,
		@Schema(description = "Instrucțiuni pas cu pas: start, viraje / schimbări de zonă, sosirea la ieșire") List<StepDto> steps) {

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	@Schema(description = "Un pas de navigare")
	public record StepDto(
			@Schema(example = "turn-left", description = "start, straight, slight-left, turn-left, slight-right, "
					+ "turn-right, u-turn, arrive") String type,
			@Schema(example = "12.0", description = "Cât se merge după acest pas, până la următorul (m)") double distanceM,
			@Schema(example = "Ieși pe ușă în HOL și virează la stânga") String text,
			@Schema(example = "HOL", description = "Reperul: camera / holul / scara în care intri, ieșirea") String landmark,
			@Schema(description = "Unde are loc pasul [x, y]") List<Double> point,
			@Schema(description = "Cel mai apropiat pericol (SIMULAT), sau null dacă pe etaj nu e foc") HazardDto hazard) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	@Schema(description = "Cea mai apropiată cameră cu foc, căldură sau fum (SIMULATE în demo)")
	public record HazardDto(long roomId, String room, @Schema(example = "FIRE") String state,
			@Schema(example = "8.0", description = "Distanța în linie dreaptă până la cameră (m)") double distanceM,
			@Schema(example = "right", description = "Față de sensul de mers: ahead, left, right, behind, here") String direction,
			@Schema(example = "Foc la 8 m în dreapta (BIROU 2)") String text) {
	}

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

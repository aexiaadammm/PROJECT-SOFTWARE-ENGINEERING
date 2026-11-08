package com.fireevac.backend.floor;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Un etaj complet, în formatul generat de tools/dxf_to_floor.py (data/sarmis/<etaj>/floor.json).
 * Același format e folosit la import (POST) și la citire (GET), deci un etaj citit se poate reimporta.
 * Coordonatele sunt în metri; un punct e [x, y]. Câmpurile necunoscute din fișier (units, origin,
 * warnings, notes...) sunt ignorate.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@Schema(description = "Plan de etaj (formatul floor.json generat de tools/dxf_to_floor.py)")
public record FloorPlanDto(
		@Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Ignorat la import") Long id,
		@Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Ignorat la import") Long buildingId,
		@NotBlank @JsonAlias("floor") @Schema(example = "parter", description = "Numele etajului (în floor.json: cheia \"floor\")") String name,
		@NotNull @Schema(example = "0", description = "0 = parter, 1 = etaj 1, -1 = subsol") Integer level,
		@Schema(example = "PLAN PARTER") String title,
		String source,
		@Size(min = 2, max = 2) @Schema(description = "[lățime, înălțime] în metri") List<@NotNull Double> sizeM,
		@Valid Scale scale,
		@Schema(description = "Segmente [x1, y1, x2, y2]") List<@NotNull @Size(min = 4, max = 4) List<@NotNull Double>> walls,
		List<@NotNull @Valid DoorDto> doors,
		List<@NotNull @Valid StairDto> stairs,
		List<@NotNull @Valid RoomDto> rooms,
		List<@NotNull @Valid MarkerDto> exits,
		@Schema(description = "Intrări pentru pompieri (opțional)") List<@NotNull @Valid MarkerDto> entrances,
		List<@NotNull @Valid ArrowDto> evacuationArrows,
		List<@NotNull @Valid MarkerDto> hydrants,
		List<@NotNull @Valid MarkerDto> extinguishers,
		@Schema(description = "Detectoare (opțional; în demo starea lor e simulată)") List<@NotNull @Valid MarkerDto> detectors) {

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Scale(@Schema(description = "unități desen → metri") Double factor) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record DoorDto(@NotNull @Size(min = 2, max = 2) List<@NotNull Double> hinge,
			@NotNull @Size(min = 2, max = 2) List<@NotNull Double> closedEnd,
			@NotNull @Size(min = 2, max = 2) List<@NotNull Double> openEnd, Double widthM, Boolean leafFound) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record StairDto(
			@NotNull @Size(min = 4, max = 4) @Schema(description = "[minX, minY, maxX, maxY]") List<@NotNull Double> bbox,
			String axis, Integer treads, Double treadM, Integer risers, Double riserM,
			@Size(min = 2, max = 2) List<@NotNull Double> notePos) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record RoomDto(
			@Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Ignorat la import; folosit ca roomId în /api/route") Long id,
			@NotBlank String name, String type, @NotNull @Size(min = 2, max = 2) List<@NotNull Double> pos) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record MarkerDto(@Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Ignorat la import") Long id,
			@NotNull @Size(min = 2, max = 2) List<@NotNull Double> pos, String block) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record ArrowDto(@NotNull @Size(min = 2, max = 2) List<@NotNull Double> pos, String block,
			@Size(min = 2, max = 2) @Schema(description = "Direcție unitară [dx, dy] sau null") List<@NotNull Double> dir) {
	}

}

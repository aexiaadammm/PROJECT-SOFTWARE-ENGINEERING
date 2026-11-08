package com.fireevac.backend.route;

import java.util.List;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import io.swagger.v3.oas.annotations.media.Schema;

/** Ruta de intervenție a pompierilor: de la intrarea aleasă până la persoană. Coordonate în metri. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record RescueRouteDto(Long floorId, Entry entry, List<Double> target, double lengthM,
		List<List<Double>> points) {

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Entry(@Schema(description = "ENTRANCE sau EXIT") String kind, long id,
			@Schema(example = "Intrarea 1") String label, String block, List<Double> pos) {
	}

}

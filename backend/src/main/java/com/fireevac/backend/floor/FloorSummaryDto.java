package com.fireevac.backend.floor;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/** Etaj fără conținutul planului (pentru listele de etaje ale unei clădiri). */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record FloorSummaryDto(Long id, int level, String name, String title, Double widthM, Double heightM) {

	public static FloorSummaryDto of(Floor f) {
		return new FloorSummaryDto(f.getId(), f.getLevel(), f.getName(), f.getTitle(), f.getWidthM(), f.getHeightM());
	}

}

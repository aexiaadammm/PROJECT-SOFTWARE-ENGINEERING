package com.fireevac.backend.building;

import java.util.List;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fireevac.backend.floor.FloorSummaryDto;

/** Clădire + lista etajelor ei (fără conținutul planului; acela vine din GET /api/floors/{id}). */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record BuildingDto(Long id, String name, double latitude, double longitude, List<FloorSummaryDto> floors) {

	static BuildingDto of(Building b, List<FloorSummaryDto> floors) {
		return new BuildingDto(b.getId(), b.getName(), b.getLatitude(), b.getLongitude(), floors);
	}

}

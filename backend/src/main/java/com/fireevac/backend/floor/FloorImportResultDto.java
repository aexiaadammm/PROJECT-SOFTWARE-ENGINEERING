package com.fireevac.backend.floor;

import java.util.Map;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/** Răspunsul la import: etajul creat și câte elemente din fiecare tip au fost salvate. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record FloorImportResultDto(Long id, Long buildingId, int level, String name, String title,
		boolean replacedExisting, Map<String, Integer> counts) {
}

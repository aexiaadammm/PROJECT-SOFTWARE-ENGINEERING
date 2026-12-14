package com.fireevac.backend.building;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.fireevac.backend.floor.FloorRepository;
import com.fireevac.backend.floor.FloorSummaryDto;

@Service
@Transactional(readOnly = true)
public class BuildingService {

	private final BuildingRepository buildings;
	private final FloorRepository floors;

	public BuildingService(BuildingRepository buildings, FloorRepository floors) {
		this.buildings = buildings;
		this.floors = floors;
	}

	public List<BuildingDto> findAll() {
		List<Building> all = buildings.findAll(Sort.by("id"));
		Map<Long, List<FloorSummaryDto>> floorsByBuilding = floors
			.findByBuildingIdInOrderByLevelAsc(all.stream().map(Building::getId).toList())
			.stream()
			.collect(Collectors.groupingBy(f -> f.getBuilding().getId(),
					Collectors.mapping(FloorSummaryDto::of, Collectors.toList())));
		return all.stream().map(b -> BuildingDto.of(b, floorsByBuilding.getOrDefault(b.getId(), List.of()))).toList();
	}

	public BuildingDto findById(Long id) {
		Building b = getEntity(id);
		List<FloorSummaryDto> fl = floors.findByBuildingIdOrderByLevelAsc(id).stream().map(FloorSummaryDto::of).toList();
		return BuildingDto.of(b, fl);
	}

	/** Pentru alte servicii: clădirea sau 404. */
	public Building getEntity(Long id) {
		return buildings.findById(id)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Clădirea " + id + " nu există"));
	}

	@Transactional
	public Building create(String name, double latitude, double longitude) {
		return buildings.save(new Building(name, latitude, longitude));
	}

	public boolean existsByName(String name) {
		return buildings.existsByName(name);
	}

}

package com.fireevac.backend.floor;

import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.fireevac.backend.building.Building;
import com.fireevac.backend.building.BuildingService;
import com.fireevac.backend.floor.element.Detector;
import com.fireevac.backend.floor.element.Door;
import com.fireevac.backend.floor.element.Entrance;
import com.fireevac.backend.floor.element.EvacuationArrow;
import com.fireevac.backend.floor.element.Exit;
import com.fireevac.backend.floor.element.Extinguisher;
import com.fireevac.backend.floor.element.FloorElementRepository;
import com.fireevac.backend.floor.element.Hydrant;
import com.fireevac.backend.floor.element.Room;
import com.fireevac.backend.floor.element.Stair;
import com.fireevac.backend.floor.element.Wall;

@Service
public class FloorService {

	private final FloorRepository floors;
	private final FloorElementRepository elements;
	private final BuildingService buildings;
	private final ApplicationEventPublisher events;

	public FloorService(FloorRepository floors, FloorElementRepository elements, BuildingService buildings,
			ApplicationEventPublisher events) {
		this.floors = floors;
		this.elements = elements;
		this.buildings = buildings;
		this.events = events;
	}

	/**
	 * Salvează un etaj complet. Dacă clădirea are deja un etaj cu același nivel, acesta e înlocuit
	 * (reimportul unui plan actualizat), cu tot cu elementele lui.
	 */
	@Transactional
	public FloorImportResultDto importFloor(Long buildingId, FloorPlanDto plan) {
		buildings.getEntity(buildingId); // 404 dacă nu există
		Optional<Floor> existing = floors.findByBuildingIdAndLevel(buildingId, plan.level());
		existing.ifPresent(old -> {
			floors.deleteWithElements(old.getId());
			events.publishEvent(new FloorReplacedEvent(old.getId()));
		});
		Building building = buildings.getEntity(buildingId); // reîncărcată: sesiunea a fost golită la ștergere

		Floor floor = floors.save(FloorPlanMapper.toFloor(building, plan));
		FloorPlanMapper.Elements els = FloorPlanMapper.toElements(floor, plan);
		elements.saveAll(els.all().toList());
		return new FloorImportResultDto(floor.getId(), buildingId, floor.getLevel(), floor.getName(), floor.getTitle(),
				existing.isPresent(), els.counts());
	}

	/** Etajul complet, în același format ca floor.json. */
	@Transactional(readOnly = true)
	public FloorPlanDto getPlan(Long floorId) {
		Floor f = floors.findById(floorId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Etajul " + floorId + " nu există"));
		Long id = f.getId();
		FloorPlanMapper.Elements els = new FloorPlanMapper.Elements(
				elements.findByFloorId(Wall.class, id), elements.findByFloorId(Door.class, id),
				elements.findByFloorId(Stair.class, id), elements.findByFloorId(Room.class, id),
				elements.findByFloorId(Exit.class, id), elements.findByFloorId(Entrance.class, id),
				elements.findByFloorId(EvacuationArrow.class, id), elements.findByFloorId(Hydrant.class, id),
				elements.findByFloorId(Extinguisher.class, id), elements.findByFloorId(Detector.class, id));
		return FloorPlanMapper.toDto(f, els);
	}

}

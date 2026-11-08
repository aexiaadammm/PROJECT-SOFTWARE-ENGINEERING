package com.fireevac.backend.fire;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.fireevac.backend.floor.Floor;
import com.fireevac.backend.floor.FloorRepository;
import com.fireevac.backend.floor.element.Detector;
import com.fireevac.backend.floor.element.FloorElementRepository;
import com.fireevac.backend.fire.FireIncident.Status;
import com.fireevac.backend.route.FloorGeometry.Place;

/** Partea de bază de date a simulării: detectoare virtuale, incidente și evenimente (pentru replay). */
@Service
class FireStore {

	/** Numele blocului pentru detectoarele generate; „simulat” apare și în nume, ca să fie evident pe plan. */
	static final String VIRTUAL_DETECTOR_BLOCK = "Detector fum (simulat)";

	private final FloorRepository floors;
	private final FloorElementRepository elements;
	private final FireIncidentRepository incidents;
	private final FireEventRepository events;

	FireStore(FloorRepository floors, FloorElementRepository elements, FireIncidentRepository incidents,
			FireEventRepository events) {
		this.floors = floors;
		this.elements = elements;
		this.incidents = incidents;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public List<Detector> detectors(long floorId) {
		return elements.findByFloorId(Detector.class, floorId);
	}

	/**
	 * Detectoarele etajului. Dacă planul nu are niciunul, generează câte un detector virtual (marcat simulat) în
	 * fiecare cameră, la poziția etichetei.
	 */
	@Transactional
	public List<Detector> ensureDetectors(long floorId, List<Place> rooms) {
		List<Detector> existing = elements.findByFloorId(Detector.class, floorId);
		if (!existing.isEmpty()) {
			return existing;
		}
		Floor floor = floors.getReferenceById(floorId);
		List<Detector> created = new ArrayList<>();
		for (Place r : rooms) {
			created.add(new Detector(floor, r.pos().x(), r.pos().y(), VIRTUAL_DETECTOR_BLOCK, true));
		}
		elements.saveAll(created);
		return created;
	}

	@Transactional
	public FireIncident createIncident(FireIncident incident) {
		return incidents.save(incident);
	}

	@Transactional
	public List<FireEvent> saveEvents(List<FireEvent> list) {
		return events.saveAll(list);
	}

	@Transactional
	public void endIncident(long incidentId, Status status, Instant at) {
		incidents.findById(incidentId).ifPresent(i -> i.end(status, at));
	}

	@Transactional(readOnly = true)
	public List<FireDtos.Incident> incidents(long floorId) {
		return incidents.findTop20ByFloorIdOrderByStartedAtDescIdDesc(floorId).stream().map(FireDtos.Incident::of).toList();
	}

	@Transactional(readOnly = true)
	public List<FireDtos.Event> events(long incidentId) {
		if (!incidents.existsById(incidentId)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Incendiul " + incidentId + " nu există");
		}
		return events.findByIncidentIdOrderByStepAscIdAsc(incidentId).stream().map(FireDtos.Event::of).toList();
	}

}

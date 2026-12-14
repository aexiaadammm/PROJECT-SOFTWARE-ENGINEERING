package com.fireevac.backend.route;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.fireevac.backend.floor.Floor;
import com.fireevac.backend.floor.FloorReplacedEvent;
import com.fireevac.backend.floor.FloorRepository;
import com.fireevac.backend.floor.element.Door;
import com.fireevac.backend.floor.element.Entrance;
import com.fireevac.backend.floor.element.Exit;
import com.fireevac.backend.floor.element.FloorElementRepository;
import com.fireevac.backend.floor.element.Room;
import com.fireevac.backend.floor.element.Stair;
import com.fireevac.backend.floor.element.Wall;
import com.fireevac.backend.route.FloorGeometry.Box;
import com.fireevac.backend.route.FloorGeometry.DoorGeom;
import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.FloorGeometry.Segment;

/**
 * Graful de navigare și împărțirea pe camere ale fiecărui etaj, construite la prima cerere și păstrate în memorie
 * (planul nu se schimbă decât la reimport, care șterge etajul vechi și anunță prin {@link FloorReplacedEvent}).
 */
@Component
public class NavGraphCache {

	/** Graful unui etaj, camerele lui, intrările pentru pompieri (marcate în plan) și geometria (uși, scări). */
	public record FloorNav(NavGraph graph, RoomMap rooms, List<Place> entrances, FloorGeometry geometry) {
	}

	private static final Logger log = LoggerFactory.getLogger(NavGraphCache.class);

	private final FloorRepository floors;
	private final FloorElementRepository elements;
	private final Map<Long, FloorNav> cache = new ConcurrentHashMap<>();

	public NavGraphCache(FloorRepository floors, FloorElementRepository elements) {
		this.floors = floors;
		this.elements = elements;
	}

	/** @throws ResponseStatusException 404 dacă etajul nu există */
	@Transactional(readOnly = true)
	public FloorNav get(long floorId) {
		FloorNav cached = cache.get(floorId);
		if (cached != null) {
			return cached;
		}
		Floor f = floors.findById(floorId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Etajul " + floorId + " nu există"));
		long t0 = System.nanoTime();
		FloorGeometry geometry = geometry(f);
		NavGraph g = NavGraph.build(geometry);
		RoomMap rooms = RoomMap.build(geometry, g);
		log.info("Graf de navigare pentru etajul {} ({}): {} noduri, {} muchii, {} camere, {} ms", floorId,
				f.getName(), g.nodeCount(), g.edgeCount(), rooms.rooms().size(), (System.nanoTime() - t0) / 1_000_000);
		List<Place> entrances = elements.findByFloorId(Entrance.class, f.getId())
			.stream()
			.map(e -> new Place(e.getId(), e.getBlock(), new Pt(e.getX(), e.getY())))
			.toList();
		FloorNav nav = new FloorNav(g, rooms, entrances, geometry);
		cache.put(floorId, nav);
		return nav;
	}

	private FloorGeometry geometry(Floor f) {
		Long id = f.getId();
		List<Segment> walls = elements.findByFloorId(Wall.class, id)
			.stream()
			.map(w -> Segment.of(w.getX1(), w.getY1(), w.getX2(), w.getY2()))
			.toList();
		List<DoorGeom> doors = elements.findByFloorId(Door.class, id)
			.stream()
			.map(d -> new DoorGeom(new Pt(d.getHingeX(), d.getHingeY()), new Pt(d.getClosedX(), d.getClosedY())))
			.toList();
		List<Box> stairs = elements.findByFloorId(Stair.class, id)
			.stream()
			.map(s -> new Box(s.getMinX(), s.getMinY(), s.getMaxX(), s.getMaxY()))
			.toList();
		List<Place> rooms = elements.findByFloorId(Room.class, id)
			.stream()
			.map(r -> new Place(r.getId(), r.getName(), new Pt(r.getX(), r.getY())))
			.toList();
		List<Place> exits = elements.findByFloorId(Exit.class, id)
			.stream()
			.map(e -> new Place(e.getId(), e.getBlock(), new Pt(e.getX(), e.getY())))
			.toList();
		double w = f.getWidthM() != null ? f.getWidthM() : 0;
		double h = f.getHeightM() != null ? f.getHeightM() : 0;
		return new FloorGeometry(w, h, walls, doors, stairs, rooms, exits);
	}

	@EventListener
	void onFloorReplaced(FloorReplacedEvent event) {
		cache.remove(event.floorId());
	}

}

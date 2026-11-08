package com.fireevac.backend.route;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.fireevac.backend.floor.Floor;
import com.fireevac.backend.floor.FloorReplacedEvent;
import com.fireevac.backend.floor.FloorRepository;
import com.fireevac.backend.floor.element.Door;
import com.fireevac.backend.floor.element.Exit;
import com.fireevac.backend.floor.element.FloorElementRepository;
import com.fireevac.backend.floor.element.Room;
import com.fireevac.backend.floor.element.Stair;
import com.fireevac.backend.floor.element.Wall;
import com.fireevac.backend.route.FloorGeometry.Box;
import com.fireevac.backend.route.FloorGeometry.DoorGeom;
import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.FloorGeometry.Segment;
import com.fireevac.backend.route.RouteFinder.NoRouteException;
import com.fireevac.backend.route.RouteFinder.Route;

/**
 * Rute de evacuare. Graful unui etaj se construiește la prima cerere și se păstrează în memorie (planul nu se
 * schimbă decât la reimport, care șterge etajul vechi și anunță prin {@link FloorReplacedEvent}).
 */
@Service
public class RouteService {

	private static final Logger log = LoggerFactory.getLogger(RouteService.class);

	private final FloorRepository floors;
	private final FloorElementRepository elements;
	private final Map<Long, NavGraph> graphs = new ConcurrentHashMap<>();

	public RouteService(FloorRepository floors, FloorElementRepository elements) {
		this.floors = floors;
		this.elements = elements;
	}

	@Transactional(readOnly = true)
	public RouteDto fromRoom(long floorId, long roomId, List<BlockedZone> zones) {
		NavGraph g = graph(floorId);
		Place room = g.rooms.get(roomId);
		if (room == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					"Camera " + roomId + " nu există pe etajul " + floorId);
		}
		return toDto(floorId, room, run(() -> RouteFinder.fromRoom(g, roomId, zones)));
	}

	@Transactional(readOnly = true)
	public RouteDto fromPoint(long floorId, double x, double y, List<BlockedZone> zones) {
		NavGraph g = graph(floorId);
		return toDto(floorId, null, run(() -> RouteFinder.fromPoint(g, new Pt(x, y), zones)));
	}

	private static Route run(java.util.function.Supplier<Route> search) {
		try {
			return search.get();
		}
		catch (NoRouteException e) {
			throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
		}
	}

	private NavGraph graph(long floorId) {
		NavGraph cached = graphs.get(floorId);
		if (cached != null) {
			return cached;
		}
		Floor f = floors.findById(floorId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Etajul " + floorId + " nu există"));
		long t0 = System.nanoTime();
		NavGraph g = NavGraph.build(geometry(f));
		log.info("Graf de navigare pentru etajul {} ({}): {} noduri, {} muchii, {} ms", floorId, f.getName(),
				g.nodeCount(), g.edgeCount(), (System.nanoTime() - t0) / 1_000_000);
		graphs.put(floorId, g);
		return g;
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

	private static RouteDto toDto(long floorId, Place room, Route r) {
		Place e = r.exit();
		int number = r.exitIndex() + 1;
		RouteDto.ExitRef exit = new RouteDto.ExitRef(e.id(), number, "Ieșirea " + number, e.name(), RouteDto.xy(e.pos()));
		return new RouteDto(floorId, RouteDto.xy(r.points().get(0)),
				room != null ? new RouteDto.RoomRef(room.id(), room.name()) : null, exit,
				Math.round(r.lengthM() * 10) / 10.0, r.points().stream().map(RouteDto::xy).toList());
	}

	@EventListener
	void onFloorReplaced(FloorReplacedEvent event) {
		graphs.remove(event.floorId());
	}

}

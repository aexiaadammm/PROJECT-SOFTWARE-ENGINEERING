package com.fireevac.backend.route;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.NavGraphCache.FloorNav;
import com.fireevac.backend.route.RoomMap.HazardMap;
import com.fireevac.backend.route.RouteFinder.NoRouteException;
import com.fireevac.backend.route.RouteFinder.Route;

/**
 * Rute de evacuare pe graful din {@link NavGraphCache}. Dacă pe etaj e un incendiu (simulat), ruta ține cont de el:
 * camerele cu foc sunt blocate, cele cu fum sau căldură sunt ocolite când se poate.
 */
@Service
public class RouteService {

	private final NavGraphCache graphs;
	private final ObjectProvider<RoomHazards> hazards;

	public RouteService(NavGraphCache graphs, ObjectProvider<RoomHazards> hazards) {
		this.graphs = graphs;
		this.hazards = hazards;
	}

	public RouteDto fromRoom(long floorId, long roomId, List<BlockedZone> zones) {
		FloorNav nav = graphs.get(floorId);
		Place room = nav.graph().rooms.get(roomId);
		if (room == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					"Camera " + roomId + " nu există pe etajul " + floorId);
		}
		HazardMap h = hazardMap(floorId, nav);
		return toDto(floorId, room, run(() -> RouteFinder.fromRoom(nav.graph(), roomId, zones, h)));
	}

	public RouteDto fromPoint(long floorId, double x, double y, List<BlockedZone> zones) {
		FloorNav nav = graphs.get(floorId);
		HazardMap h = hazardMap(floorId, nav);
		return toDto(floorId, null, run(() -> RouteFinder.fromPoint(nav.graph(), new Pt(x, y), zones, h)));
	}

	private HazardMap hazardMap(long floorId, FloorNav nav) {
		RoomHazards source = hazards.getIfAvailable();
		Map<Long, Hazard> byRoom = source == null ? Map.of() : source.roomHazards(floorId);
		return nav.rooms().hazards(byRoom);
	}

	private static Route run(Supplier<Route> search) {
		try {
			return search.get();
		}
		catch (NoRouteException e) {
			throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
		}
	}

	private static RouteDto toDto(long floorId, Place room, Route r) {
		Place e = r.exit();
		int number = r.exitIndex() + 1;
		RouteDto.ExitRef exit = new RouteDto.ExitRef(e.id(), number, "Ieșirea " + number, e.name(), RouteDto.xy(e.pos()));
		return new RouteDto(floorId, RouteDto.xy(r.points().get(0)),
				room != null ? new RouteDto.RoomRef(room.id(), room.name()) : null, exit,
				Math.round(r.lengthM() * 10) / 10.0, r.points().stream().map(RouteDto::xy).toList());
	}

}

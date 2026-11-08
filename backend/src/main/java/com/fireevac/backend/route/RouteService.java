package com.fireevac.backend.route;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.NavGraphCache.FloorNav;
import com.fireevac.backend.route.RoomMap.HazardMap;
import com.fireevac.backend.route.RouteFinder.NoRouteException;
import com.fireevac.backend.route.RouteFinder.Route;

/**
 * Rute de evacuare pe graful din {@link NavGraphCache}. Ruta ține cont de costurile pe camere din toate sursele
 * ({@link RoomCostSource}): focul simulat (camerele cu foc sunt blocate, cele cu fum sau căldură ocolite când se
 * poate) și rapoartele ocupanților („drum blocat” face holul mai „scump”).
 */
@Service
public class RouteService {

	private final NavGraphCache graphs;
	private final List<RoomCostSource> sources;

	public RouteService(NavGraphCache graphs, List<RoomCostSource> sources) {
		this.graphs = graphs;
		this.sources = sources;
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
		Map<Long, Double> factors = new HashMap<>();
		for (RoomCostSource source : sources) {
			source.roomCostFactors(floorId).forEach((room, f) -> factors.merge(room, f, (a, b) -> a * b));
		}
		return nav.rooms().costs(factors);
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

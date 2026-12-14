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
	private final List<RoomHazardSource> hazardSources;

	public RouteService(NavGraphCache graphs, List<RoomCostSource> sources, List<RoomHazardSource> hazardSources) {
		this.graphs = graphs;
		this.sources = sources;
		this.hazardSources = hazardSources;
	}

	public RouteDto fromRoom(long floorId, long roomId, List<BlockedZone> zones) {
		FloorNav nav = graphs.get(floorId);
		Place room = nav.graph().rooms.get(roomId);
		if (room == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					"Camera " + roomId + " nu există pe etajul " + floorId);
		}
		HazardMap h = hazardMap(floorId, nav);
		return toDto(floorId, nav, room, run(() -> RouteFinder.fromRoom(nav.graph(), roomId, zones, h)));
	}

	public RouteDto fromPoint(long floorId, double x, double y, List<BlockedZone> zones) {
		FloorNav nav = graphs.get(floorId);
		HazardMap h = hazardMap(floorId, nav);
		return toDto(floorId, nav, null, run(() -> RouteFinder.fromPoint(nav.graph(), new Pt(x, y), zones, h)));
	}

	/** De unde intră pompierii: o intrare marcată în plan sau, dacă nu sunt, o ieșire. */
	public enum EntryKind {
		ENTRANCE, EXIT
	}

	/**
	 * Ruta de intervenție: de la o intrare (sau ieșire) aleasă până la un punct (persoana care cere ajutor), evitând
	 * focul și ținând cont de rapoartele ocupanților, ca la evacuare.
	 */
	public RescueRouteDto rescue(long floorId, EntryKind kind, long entryId, double x, double y) {
		FloorNav nav = graphs.get(floorId);
		Place entry;
		String label;
		if (kind == EntryKind.ENTRANCE) {
			int i = indexOf(nav.entrances(), entryId);
			if (i < 0) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND,
						"Intrarea " + entryId + " nu există pe etajul " + floorId);
			}
			entry = nav.entrances().get(i);
			label = "Intrarea " + (i + 1);
		}
		else {
			int i = indexOf(nav.graph().exits, entryId);
			if (i < 0) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND,
						"Ieșirea " + entryId + " nu există pe etajul " + floorId);
			}
			entry = nav.graph().exits.get(i);
			label = "Ieșirea " + (i + 1);
		}
		HazardMap h = hazardMap(floorId, nav);
		Pt target = new Pt(x, y);
		RouteFinder.Path path;
		try {
			path = RouteFinder.between(nav.graph(), entry.pos(), target, List.of(), h);
		}
		catch (NoRouteException e) {
			throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
		}
		return new RescueRouteDto(floorId,
				new RescueRouteDto.Entry(kind.name(), entry.id(), label, entry.name(), RouteDto.xy(entry.pos())),
				RouteDto.xy(target), Math.round(path.lengthM() * 10) / 10.0,
				path.points().stream().map(RouteDto::xy).toList());
	}

	private static int indexOf(List<Place> places, long id) {
		for (int i = 0; i < places.size(); i++) {
			if (places.get(i).id() == id) {
				return i;
			}
		}
		return -1;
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

	private RouteDto toDto(long floorId, FloorNav nav, Place room, Route r) {
		Place e = r.exit();
		int number = r.exitIndex() + 1;
		String label = "Ieșirea " + number;
		RouteDto.ExitRef exit = new RouteDto.ExitRef(e.id(), number, label, e.name(), RouteDto.xy(e.pos()));
		List<NavInstructions.Step> steps = NavInstructions.build(r.points(),
				NavInstructions.plan(nav.rooms(), nav.geometry()), hazardRooms(floorId, nav),
				room != null ? room.name() : null, label);
		return new RouteDto(floorId, RouteDto.xy(r.points().get(0)),
				room != null ? new RouteDto.RoomRef(room.id(), room.name()) : null, exit,
				Math.round(r.lengthM() * 10) / 10.0, r.points().stream().map(RouteDto::xy).toList(),
				steps.stream().map(RouteService::stepDto).toList());
	}

	private List<NavInstructions.HazardRoom> hazardRooms(long floorId, FloorNav nav) {
		Map<Long, Hazard> worst = new HashMap<>();
		for (RoomHazardSource source : hazardSources) {
			source.roomHazards(floorId).forEach((id, h) -> worst.merge(id, h, (a, b) -> a.ordinal() >= b.ordinal() ? a : b));
		}
		Map<Long, String> names = new HashMap<>();
		nav.rooms().rooms().forEach(p -> names.put(p.id(), p.name()));
		List<NavInstructions.HazardRoom> out = new java.util.ArrayList<>();
		worst.forEach((id, h) -> {
			if (names.containsKey(id)) {
				out.add(new NavInstructions.HazardRoom(id, names.get(id), h, nav.rooms().nodesIn(id)));
			}
		});
		return out;
	}

	private static RouteDto.StepDto stepDto(NavInstructions.Step s) {
		NavInstructions.NearHazard h = s.hazard();
		RouteDto.HazardDto hazard = h == null ? null
				: new RouteDto.HazardDto(h.roomId(), h.room(), h.state().name(), h.distanceM(), h.side().code, h.text());
		return new RouteDto.StepDto(s.type(), s.distanceM(), s.text(), s.landmark(), RouteDto.xy(s.point()), hazard);
	}

}

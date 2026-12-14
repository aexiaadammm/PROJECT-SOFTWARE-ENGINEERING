package com.fireevac.backend.floor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import com.fireevac.backend.building.Building;
import com.fireevac.backend.floor.FloorPlanDto.ArrowDto;
import com.fireevac.backend.floor.FloorPlanDto.DoorDto;
import com.fireevac.backend.floor.FloorPlanDto.MarkerDto;
import com.fireevac.backend.floor.FloorPlanDto.RoomDto;
import com.fireevac.backend.floor.FloorPlanDto.StairDto;
import com.fireevac.backend.floor.element.Detector;
import com.fireevac.backend.floor.element.Door;
import com.fireevac.backend.floor.element.Entrance;
import com.fireevac.backend.floor.element.EvacuationArrow;
import com.fireevac.backend.floor.element.Exit;
import com.fireevac.backend.floor.element.Extinguisher;
import com.fireevac.backend.floor.element.FloorElement;
import com.fireevac.backend.floor.element.Hydrant;
import com.fireevac.backend.floor.element.PointElement;
import com.fireevac.backend.floor.element.Room;
import com.fireevac.backend.floor.element.Stair;
import com.fireevac.backend.floor.element.Wall;

/** Conversie între formatul floor.json ({@link FloorPlanDto}) și entități. */
final class FloorPlanMapper {

	/** Toate elementele unui etaj, grupate pe tip. */
	record Elements(List<Wall> walls, List<Door> doors, List<Stair> stairs, List<Room> rooms, List<Exit> exits,
			List<Entrance> entrances, List<EvacuationArrow> evacuationArrows, List<Hydrant> hydrants,
			List<Extinguisher> extinguishers, List<Detector> detectors) {

		Stream<FloorElement> all() {
			return Stream.of(walls, doors, stairs, rooms, exits, entrances, evacuationArrows, hydrants, extinguishers,
					detectors).flatMap(List::stream);
		}

		/** Numărul de elemente pe tip, cu cheile din floor.json. */
		Map<String, Integer> counts() {
			Map<String, Integer> c = new LinkedHashMap<>();
			c.put("walls", walls.size());
			c.put("doors", doors.size());
			c.put("stairs", stairs.size());
			c.put("rooms", rooms.size());
			c.put("exits", exits.size());
			c.put("entrances", entrances.size());
			c.put("evacuation_arrows", evacuationArrows.size());
			c.put("hydrants", hydrants.size());
			c.put("extinguishers", extinguishers.size());
			c.put("detectors", detectors.size());
			return c;
		}
	}

	private FloorPlanMapper() {
	}

	static Floor toFloor(Building building, FloorPlanDto p) {
		Double w = at(p.sizeM(), 0);
		Double h = at(p.sizeM(), 1);
		Double scale = p.scale() != null ? p.scale().factor() : null;
		return new Floor(building, p.level(), p.name(), p.title(), p.source(), w, h, scale);
	}

	static Elements toElements(Floor f, FloorPlanDto p) {
		return new Elements(
				map(p.walls(), s -> new Wall(f, s.get(0), s.get(1), s.get(2), s.get(3))),
				map(p.doors(), d -> new Door(f, d.hinge().get(0), d.hinge().get(1), d.closedEnd().get(0),
						d.closedEnd().get(1), d.openEnd().get(0), d.openEnd().get(1), d.widthM(), d.leafFound())),
				map(p.stairs(), s -> new Stair(f, s.bbox().get(0), s.bbox().get(1), s.bbox().get(2), s.bbox().get(3),
						s.axis(), s.treads(), s.treadM(), s.risers(), s.riserM(), at(s.notePos(), 0),
						at(s.notePos(), 1))),
				map(p.rooms(), r -> new Room(f, r.name(), r.type(), r.pos().get(0), r.pos().get(1))),
				map(p.exits(), m -> new Exit(f, m.pos().get(0), m.pos().get(1), m.block())),
				map(p.entrances(), m -> new Entrance(f, m.pos().get(0), m.pos().get(1), m.block())),
				map(p.evacuationArrows(), a -> new EvacuationArrow(f, a.pos().get(0), a.pos().get(1), a.block(),
						at(a.dir(), 0), at(a.dir(), 1))),
				map(p.hydrants(), m -> new Hydrant(f, m.pos().get(0), m.pos().get(1), m.block())),
				map(p.extinguishers(), m -> new Extinguisher(f, m.pos().get(0), m.pos().get(1), m.block())),
				map(p.detectors(), m -> new Detector(f, m.pos().get(0), m.pos().get(1), m.block())));
	}

	static FloorPlanDto toDto(Floor f, Elements e) {
		return new FloorPlanDto(f.getId(), f.getBuilding().getId(), f.getName(), f.getLevel(), f.getTitle(),
				f.getSource(), point(f.getWidthM(), f.getHeightM()), new FloorPlanDto.Scale(f.getScaleFactor()),
				map(e.walls(), w -> List.of(w.getX1(), w.getY1(), w.getX2(), w.getY2())),
				map(e.doors(), d -> new DoorDto(List.of(d.getHingeX(), d.getHingeY()),
						List.of(d.getClosedX(), d.getClosedY()), List.of(d.getOpenX(), d.getOpenY()), d.getWidthM(),
						d.getLeafFound())),
				map(e.stairs(), s -> new StairDto(List.of(s.getMinX(), s.getMinY(), s.getMaxX(), s.getMaxY()),
						s.getAxis(), s.getTreads(), s.getTreadM(), s.getRisers(), s.getRiserM(),
						point(s.getNoteX(), s.getNoteY()))),
				map(e.rooms(), r -> new RoomDto(r.getId(), r.getName(), r.getType(), List.of(r.getX(), r.getY()))),
				map(e.exits(), FloorPlanMapper::marker),
				map(e.entrances(), FloorPlanMapper::marker),
				map(e.evacuationArrows(), a -> new ArrowDto(List.of(a.getX(), a.getY()), a.getBlock(),
						point(a.getDirX(), a.getDirY()))),
				map(e.hydrants(), FloorPlanMapper::marker),
				map(e.extinguishers(), FloorPlanMapper::marker),
				// Detectoarele virtuale (simulare) nu fac parte din plan; reimportat, planul nu trebuie să le conțină.
				map(e.detectors().stream().filter(d -> !d.isSimulated()).toList(), FloorPlanMapper::marker));
	}

	private static MarkerDto marker(PointElement p) {
		return new MarkerDto(p.getId(), List.of(p.getX(), p.getY()), p.getBlock());
	}

	private static List<Double> point(Double x, Double y) {
		return x != null && y != null ? List.of(x, y) : null;
	}

	private static Double at(List<Double> list, int i) {
		return list != null ? list.get(i) : null;
	}

	/** Listele lipsă din JSON (ex. „entrances”) sunt tratate ca goale. */
	private static <A, B> List<B> map(List<A> in, Function<A, B> fn) {
		return in == null ? List.of() : in.stream().map(fn).toList();
	}

}

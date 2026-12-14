package com.fireevac.backend.occupant;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fireevac.backend.fire.FireResetEvent;
import com.fireevac.backend.floor.FloorRepository;
import com.fireevac.backend.occupant.OccupantDtos.BlockedRoom;
import com.fireevac.backend.occupant.OccupantDtos.BlockedRooms;
import com.fireevac.backend.occupant.OccupantDtos.OccupantsUpdate;
import com.fireevac.backend.occupant.OccupantDtos.ReportRequest;
import com.fireevac.backend.occupant.OccupantDtos.ReportView;
import com.fireevac.backend.occupant.OccupantReport.Type;
import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.NavGraphCache;
import com.fireevac.backend.route.Pt;
import com.fireevac.backend.route.RoomCostSource;
import com.fireevac.backend.route.RoomMap;

/**
 * Rapoartele ocupanților. Fiecare raport se salvează (neconfirmat), apoi:
 * <ul>
 * <li>dispeceratul primește starea clădirii pe /topic/building/{id}/occupants (urgențe, câți sunt în siguranță,
 * fum și drumuri blocate raportate);</li>
 * <li>un „drum blocat” face camera (holul) mai „scumpă” în rutele tuturor ocupanților de pe etaj, cu
 * {@value #BLOCKED_FACTOR_PER_REPORT}× pe fiecare raport, până la {@value #BLOCKED_FACTOR_MAX}× (nu blochează de
 * tot: raportul nu e confirmat). Ocupanții primesc lista pe /topic/floor/{id}/reports și își recalculează ruta.</li>
 * </ul>
 * Rapoartele expiră pentru rută după {@code fireevac.reports.blocked-ttl-minutes} și se închid când simularea
 * etajului e resetată.
 */
@Service
public class OccupantReportService implements RoomCostSource {

	static final double BLOCKED_FACTOR_PER_REPORT = 4.0;
	static final double BLOCKED_FACTOR_MAX = 20.0;
	/** Câte rapoarte poate trimite o sesiune pe minut (protecție simplă: endpoint-ul e public). */
	static final int MAX_REPORTS_PER_MINUTE = 10;
	private static final int HAZARDS_SHOWN = 20;
	private static final Pattern UUID = Pattern
		.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

	public static String buildingTopic(long buildingId) {
		return "/topic/building/" + buildingId + "/occupants";
	}

	public static String floorTopic(long floorId) {
		return "/topic/floor/" + floorId + "/reports";
	}

	private static final Logger log = LoggerFactory.getLogger(OccupantReportService.class);

	private final OccupantReportRepository reports;
	private final FloorRepository floors;
	private final NavGraphCache graphs;
	private final SimpMessageSendingOperations messaging;
	private final Duration blockedTtl;
	private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();

	public OccupantReportService(OccupantReportRepository reports, FloorRepository floors, NavGraphCache graphs,
			SimpMessageSendingOperations messaging,
			@Value("${fireevac.reports.blocked-ttl-minutes:15}") long blockedTtlMinutes) {
		this.reports = reports;
		this.floors = floors;
		this.graphs = graphs;
		this.messaging = messaging;
		this.blockedTtl = Duration.ofMinutes(blockedTtlMinutes);
	}

	/**
	 * Salvează raportul și anunță dispeceratul (și ocupanții etajului, pentru „drum blocat”). Fără tranzacție la
	 * nivel de metodă: raportul e salvat (commit) înainte de mesaje, ca o rută recalculată imediat să-l vadă.
	 */
	public ReportView submit(ReportRequest req) {
		if (!UUID.matcher(req.sessionId()).matches()) {
			throw bad(HttpStatus.BAD_REQUEST, "Id-ul de sesiune trebuie să fie un UUID.");
		}
		long buildingId = floors.findBuildingId(req.floorId())
			.orElseThrow(() -> bad(HttpStatus.NOT_FOUND, "Etajul " + req.floorId() + " nu există"));
		RoomMap rooms = graphs.get(req.floorId()).rooms();
		if (req.reasons() != null && !req.reasons().isEmpty() && req.type() != Type.NEED_HELP) {
			throw bad(HttpStatus.BAD_REQUEST, "Motivele se dau doar pentru „Am nevoie de ajutor”.");
		}
		boolean hasPoint = req.x() != null && req.y() != null;
		if (req.type().needsPlace() && req.roomId() == null && !hasPoint) {
			throw bad(HttpStatus.BAD_REQUEST, "Alege camera sau punctul de pe plan unde ești.");
		}
		Long roomId = req.roomId();
		if (roomId != null && !rooms.contains(roomId)) {
			throw bad(HttpStatus.NOT_FOUND, "Camera " + roomId + " nu există pe etajul " + req.floorId());
		}
		Double x = req.x();
		Double y = req.y();
		if (roomId == null && hasPoint) {
			roomId = rooms.roomAt(new Pt(x, y));
		}
		if (roomId != null && !hasPoint) {
			Place p = place(rooms, roomId);
			x = p.pos().x();
			y = p.pos().y();
		}
		if (req.type() == Type.ROUTE_BLOCKED && roomId == null) {
			throw bad(HttpStatus.UNPROCESSABLE_ENTITY,
					"Locul ales nu e într-un hol sau o cameră de pe plan; alege-l din listă sau mai aproape de etichetă.");
		}
		rateLimit(req.sessionId());

		String roomName = roomId == null ? null : place(rooms, roomId).name();
		OccupantReport saved = reports.save(new OccupantReport(req.sessionId(), buildingId, req.floorId(), roomId, roomName,
				x, y, req.type(), req.reasons(), Instant.now().truncatedTo(ChronoUnit.MILLIS)));
		ReportView view = ReportView.of(saved);
		log.info("Raport ocupant {} {} pe etajul {} ({})", view.sessionTag(), req.type(), req.floorId(), roomName);

		messaging.convertAndSend(buildingTopic(buildingId), occupants(buildingId, view));
		if (req.type() == Type.ROUTE_BLOCKED) {
			messaging.convertAndSend(floorTopic(req.floorId()), blocked(req.floorId()));
		}
		return view;
	}

	/** Holurile raportate ca blocate pe etaj (rapoarte active, mai noi decât TTL-ul). */
	public BlockedRooms blocked(long floorId) {
		Instant since = Instant.now().minus(blockedTtl);
		Map<Long, List<OccupantReport>> byRoom = new LinkedHashMap<>();
		for (OccupantReport r : reports.findByFloorIdAndTypeAndClearedAtIsNullAndCreatedAtAfter(floorId,
				Type.ROUTE_BLOCKED, since)) {
			if (r.getRoomId() != null) {
				byRoom.computeIfAbsent(r.getRoomId(), k -> new ArrayList<>()).add(r);
			}
		}
		List<BlockedRoom> rooms = byRoom.values()
			.stream()
			.map(list -> {
				OccupantReport last = list.stream().max(Comparator.comparing(OccupantReport::getCreatedAt)).orElseThrow();
				return new BlockedRoom(last.getRoomId(), last.getRoomName(), list.size(), factor(list.size()),
						last.getCreatedAt());
			})
			.sorted(Comparator.comparing(BlockedRoom::roomId))
			.toList();
		return new BlockedRooms(floorId, rooms);
	}

	@Override
	public Map<Long, Double> roomCostFactors(long floorId) {
		Map<Long, Double> out = new HashMap<>();
		for (BlockedRoom b : blocked(floorId).rooms()) {
			out.put(b.roomId(), b.costFactor());
		}
		return out;
	}

	/**
	 * Starea ocupanților clădirii. Lista de urgențe: ocupanții (după id-ul de sesiune) al căror ultim mesaj dintre
	 * „Am nevoie de ajutor” și „Sunt în siguranță” e cererea de ajutor.
	 */
	public OccupantsUpdate occupants(long buildingId) {
		return occupants(buildingId, null);
	}

	private OccupantsUpdate occupants(long buildingId, ReportView trigger) {
		List<OccupantReport> active = reports.findByBuildingIdAndClearedAtIsNullOrderByCreatedAtAscIdAsc(buildingId);
		Map<String, OccupantReport> lastStatus = new LinkedHashMap<>();
		List<ReportView> hazards = new ArrayList<>();
		for (OccupantReport r : active) {
			if (r.getType() == Type.SAFE || r.getType() == Type.NEED_HELP) {
				lastStatus.remove(r.getSessionId());
				lastStatus.put(r.getSessionId(), r);
			}
			else {
				hazards.add(0, ReportView.of(r));
			}
		}
		List<ReportView> emergencies = lastStatus.values()
			.stream()
			.filter(r -> r.getType() == Type.NEED_HELP)
			.map(ReportView::of)
			.toList();
		int safe = (int) lastStatus.values().stream().filter(r -> r.getType() == Type.SAFE).count();
		return new OccupantsUpdate(buildingId, Instant.now().truncatedTo(ChronoUnit.MILLIS), trigger, emergencies, safe,
				hazards.subList(0, Math.min(HAZARDS_SHOWN, hazards.size())), people(active));
	}

	/** Starea și ultimul loc cunoscut al fiecărui ocupant (rapoartele sunt în ordinea sosirii). */
	static List<OccupantDtos.OccupantView> people(List<OccupantReport> active) {
		Map<String, OccupantReport> lastStatus = new LinkedHashMap<>();
		Map<String, OccupantReport> lastPlace = new HashMap<>();
		Map<String, OccupantReport> last = new HashMap<>();
		Map<String, Instant> helpSince = new HashMap<>();
		for (OccupantReport r : active) {
			String s = r.getSessionId();
			lastStatus.putIfAbsent(s, null);
			last.put(s, r);
			if (r.getX() != null && r.getY() != null) {
				lastPlace.put(s, r);
			}
			if (r.getType() == Type.SAFE) {
				lastStatus.put(s, r);
				helpSince.remove(s);
			}
			else if (r.getType() == Type.NEED_HELP) {
				lastStatus.put(s, r);
				helpSince.putIfAbsent(s, r.getCreatedAt());
			}
		}
		List<OccupantDtos.OccupantView> out = new ArrayList<>();
		lastStatus.forEach((s, st) -> {
			OccupantReport place = lastPlace.get(s);
			String status = st == null ? "UNKNOWN" : st.getType().name();
			Instant since = st == null ? last.get(s).getCreatedAt()
					: st.getType() == Type.NEED_HELP ? helpSince.get(s) : st.getCreatedAt();
			List<Double> pos = place == null ? null : List.of(place.getX(), place.getY());
			out.add(new OccupantDtos.OccupantView(OccupantDtos.tag(s), status, place == null ? null : place.getFloorId(),
					place == null ? null : place.getRoomId(), place == null ? null : place.getRoomName(), pos,
					st != null && st.getType() == Type.NEED_HELP ? st.getReasons() : java.util.Set.of(), since,
					last.get(s).getCreatedAt()));
		});
		return out;
	}

	/** Exercițiul s-a încheiat pe etaj: rapoartele de acolo nu mai contează (rămân în DB ca istoric). */
	@EventListener
	void onFireReset(FireResetEvent event) {
		int n = reports.clearFloor(event.floorId(), Instant.now());
		if (n == 0) {
			return;
		}
		log.info("{} rapoarte ale ocupanților închise la resetarea etajului {}", n, event.floorId());
		messaging.convertAndSend(floorTopic(event.floorId()), blocked(event.floorId()));
		floors.findBuildingId(event.floorId())
			.ifPresent(b -> messaging.convertAndSend(buildingTopic(b), occupants(b, null)));
	}

	static double factor(int reportCount) {
		return Math.min(BLOCKED_FACTOR_MAX, 1 + BLOCKED_FACTOR_PER_REPORT * reportCount);
	}

	private void rateLimit(String sessionId) {
		Instant now = Instant.now();
		if (recent.size() > 10_000) {
			recent.clear();
		}
		Deque<Instant> times = recent.computeIfAbsent(sessionId, k -> new ArrayDeque<>());
		synchronized (times) {
			while (!times.isEmpty() && times.peekFirst().isBefore(now.minusSeconds(60))) {
				times.pollFirst();
			}
			if (times.size() >= MAX_REPORTS_PER_MINUTE) {
				throw bad(HttpStatus.TOO_MANY_REQUESTS, "Prea multe rapoarte într-un minut; încearcă din nou puțin mai târziu.");
			}
			times.addLast(now);
		}
	}

	private static Place place(RoomMap rooms, long roomId) {
		return rooms.rooms().stream().filter(r -> r.id() == roomId).findFirst().orElseThrow();
	}

	private static ResponseStatusException bad(HttpStatus status, String msg) {
		return new ResponseStatusException(status, msg);
	}

}

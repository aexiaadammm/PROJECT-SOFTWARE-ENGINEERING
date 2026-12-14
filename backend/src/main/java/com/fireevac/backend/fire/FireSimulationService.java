package com.fireevac.backend.fire;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fireevac.backend.floor.FloorReplacedEvent;
import com.fireevac.backend.floor.element.Detector;
import com.fireevac.backend.fire.FireDtos.DetectorState;
import com.fireevac.backend.fire.FireDtos.FireState;
import com.fireevac.backend.fire.FireDtos.RoomState;
import com.fireevac.backend.fire.FireIncident.Status;
import com.fireevac.backend.route.FloorGeometry.Place;
import com.fireevac.backend.route.Hazard;
import com.fireevac.backend.route.NavGraphCache;
import com.fireevac.backend.route.Pt;
import com.fireevac.backend.route.RoomCostSource;
import com.fireevac.backend.route.RoomHazardSource;
import com.fireevac.backend.route.RoomMap;

import jakarta.annotation.PreDestroy;

/**
 * Simularea incendiului (DEMO — nimic nu vine de la senzori reali). Pe fiecare etaj poate arde cel mult un incendiu.
 * La pornire, camera aleasă se umple de fum; apoi, la fiecare {@code fireevac.fire.step-seconds} secunde, focul
 * avansează după {@link FireSpread}. Fiecare schimbare devine un eveniment al detectorului din cameră (salvat în DB)
 * și starea etajului se trimite pe WebSocket la /topic/floor/{floorId}. Rutele de evacuare citesc starea prin
 * {@link RoomCostSource}. Resetarea anunță {@link FireResetEvent}.
 */
@Service
public class FireSimulationService implements RoomCostSource, RoomHazardSource {

	public static final String TOPIC = "/topic/floor/";

	private static final Logger log = LoggerFactory.getLogger(FireSimulationService.class);

	/** Detector în memorie: unde e și în ce cameră a căzut. */
	private record DetectorRef(long id, Pt pos, Long roomId, boolean simulated) {
	}

	/** Incendiul activ (sau oprit, dar încă nerestat) de pe un etaj. */
	private static final class FloorFire {

		final FireIncident incident;
		final RoomMap rooms;
		final List<DetectorRef> detectors;
		final Map<Long, Hazard> levels = new ConcurrentHashMap<>();
		int step;
		boolean running = true;
		ScheduledFuture<?> task;

		FloorFire(FireIncident incident, RoomMap rooms, List<DetectorRef> detectors) {
			this.incident = incident;
			this.rooms = rooms;
			this.detectors = detectors;
		}
	}

	private final NavGraphCache graphs;
	private final FireStore store;
	private final SimpMessageSendingOperations messaging;
	private final ApplicationEventPublisher events;
	private final int stepSeconds;
	private final ScheduledExecutorService scheduler;
	private final Map<Long, FloorFire> fires = new ConcurrentHashMap<>();
	/** Pornirea, pașii, oprirea și resetarea se fac pe rând (traficul e mic; ordinea evenimentelor contează). */
	private final Object lock = new Object();

	public FireSimulationService(NavGraphCache graphs, FireStore store, SimpMessageSendingOperations messaging,
			ApplicationEventPublisher events, @Value("${fireevac.fire.step-seconds:5}") int stepSeconds) {
		if (stepSeconds < 1) {
			throw new IllegalArgumentException("fireevac.fire.step-seconds trebuie să fie cel puțin 1");
		}
		this.graphs = graphs;
		this.store = store;
		this.messaging = messaging;
		this.events = events;
		this.stepSeconds = stepSeconds;
		this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "fire-simulation");
			t.setDaemon(true);
			return t;
		});
	}

	public FireState start(long floorId, long roomId) {
		RoomMap rooms = graphs.get(floorId).rooms();
		if (!rooms.contains(roomId)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					"Camera " + roomId + " nu există pe etajul " + floorId);
		}
		synchronized (lock) {
			FloorFire previous = fires.get(floorId);
			if (previous != null && previous.running) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Pe etajul " + floorId
						+ " arde deja un incendiu (id " + previous.incident.getId() + "). Oprește-l sau resetează-l.");
			}
			fires.remove(floorId);

			List<DetectorRef> detectors = new ArrayList<>();
			for (Detector d : store.ensureDetectors(floorId, rooms.rooms())) {
				Pt pos = new Pt(d.getX(), d.getY());
				detectors.add(new DetectorRef(d.getId(), pos, rooms.roomAt(pos), d.isSimulated()));
			}
			Place origin = room(rooms, roomId);
			Instant now = now();
			FireIncident incident = store
				.createIncident(new FireIncident(floorId, roomId, origin.name(), stepSeconds, now));
			FloorFire fire = new FloorFire(incident, rooms, List.copyOf(detectors));
			fire.levels.put(roomId, Hazard.SMOKE);
			List<FireEvent> events = record(fire, Map.of(roomId, Hazard.SMOKE), now);
			fires.put(floorId, fire);
			fire.task = scheduler.scheduleAtFixedRate(() -> scheduledStep(floorId), stepSeconds, stepSeconds,
					TimeUnit.SECONDS);
			log.info("Incendiu SIMULAT {} pornit pe etajul {} în camera {} ({}), pas {} s, {} detectoare", incident.getId(),
					floorId, roomId, origin.name(), stepSeconds, detectors.size());
			return publish(floorId, state(floorId, fire, events, now));
		}
	}

	/**
	 * Un pas al simulării (apelat de planificator; public ca să poată fi rulat și manual, ex. din teste).
	 * @return starea nouă, sau null dacă pe etaj nu arde nimic
	 */
	public FireState step(long floorId) {
		synchronized (lock) {
			FloorFire fire = fires.get(floorId);
			if (fire == null || !fire.running) {
				return null;
			}
			Map<Long, Hazard> changes = FireSpread.step(fire.levels, fire.rooms::neighbours);
			Instant now = now();
			if (changes.isEmpty()) {
				return state(floorId, fire, List.of(), now);
			}
			fire.step++;
			fire.levels.putAll(changes);
			List<FireEvent> events = record(fire, changes, now);
			return publish(floorId, state(floorId, fire, events, now));
		}
	}

	private void scheduledStep(long floorId) {
		try {
			step(floorId);
		}
		catch (RuntimeException e) {
			// Fără catch, o excepție ar opri definitiv pașii programați.
			log.error("Pasul simulării de incendiu pe etajul {} a eșuat", floorId, e);
		}
	}

	/** Oprește extinderea; camerele rămân cum sunt (și rutele le ocolesc în continuare). */
	public FireState stop(long floorId) {
		graphs.get(floorId);
		synchronized (lock) {
			FloorFire fire = fires.get(floorId);
			if (fire == null || !fire.running) {
				throw new ResponseStatusException(HttpStatus.CONFLICT,
						"Pe etajul " + floorId + " nu e niciun incendiu în desfășurare.");
			}
			fire.task.cancel(false);
			fire.running = false;
			Instant now = now();
			store.endIncident(fire.incident.getId(), Status.STOPPED, now);
			log.info("Incendiu SIMULAT {} oprit pe etajul {}", fire.incident.getId(), floorId);
			return publish(floorId, state(floorId, fire, List.of(), now));
		}
	}

	/** Șterge focul de pe etaj (evenimentele rămân în DB pentru replay). Merge și dacă nu ardea nimic. */
	public FireState reset(long floorId) {
		RoomMap rooms = graphs.get(floorId).rooms();
		synchronized (lock) {
			FloorFire fire = fires.remove(floorId);
			Instant now = now();
			if (fire != null) {
				fire.task.cancel(false);
				store.endIncident(fire.incident.getId(), Status.RESET, now);
				log.info("Incendiu SIMULAT {} resetat pe etajul {}", fire.incident.getId(), floorId);
			}
			events.publishEvent(new FireResetEvent(floorId));
			return publish(floorId, clearState(floorId, rooms, now));
		}
	}

	/** Starea curentă a etajului (fără evenimente noi). */
	public FireState state(long floorId) {
		RoomMap rooms = graphs.get(floorId).rooms();
		FloorFire fire = fires.get(floorId);
		return fire == null ? clearState(floorId, rooms, now()) : state(floorId, fire, List.of(), now());
	}

	/** Starea tuturor etajelor cu incendiu (în desfășurare sau oprit, dar nerestat), după id-ul etajului. */
	public List<FireState> activeFires() {
		synchronized (lock) {
			return fires.entrySet()
				.stream()
				.sorted(Map.Entry.comparingByKey())
				.map(e -> state(e.getKey(), e.getValue(), List.of(), now()))
				.toList();
		}
	}

	public List<FireDtos.Incident> incidents(long floorId) {
		return store.incidents(floorId);
	}

	public List<FireDtos.Event> events(long incidentId) {
		return store.events(incidentId);
	}

	/** Starea camerelor atinse de foc pe etaj (camerele libere lipsesc). */
	@Override
	public Map<Long, Hazard> roomHazards(long floorId) {
		FloorFire fire = fires.get(floorId);
		return fire == null ? Map.of() : Map.copyOf(fire.levels);
	}

	@Override
	public Map<Long, Double> roomCostFactors(long floorId) {
		Map<Long, Double> out = new java.util.HashMap<>();
		roomHazards(floorId).forEach((room, h) -> out.put(room, h.costFactor()));
		return out;
	}

	/** Etajul reimportat: camerele vechi nu mai există, deci și incendiul lor se încheie. */
	@EventListener
	void onFloorReplaced(FloorReplacedEvent event) {
		synchronized (lock) {
			FloorFire fire = fires.remove(event.floorId());
			if (fire != null) {
				fire.task.cancel(false);
				store.endIncident(fire.incident.getId(), Status.RESET, now());
			}
		}
	}

	@PreDestroy
	void shutdown() {
		scheduler.shutdownNow();
	}

	/** Câte un eveniment pentru fiecare detector din camerele schimbate (sau unul fără detector, dacă nu are). */
	private List<FireEvent> record(FloorFire fire, Map<Long, Hazard> changes, Instant at) {
		List<FireEvent> out = new ArrayList<>();
		changes.forEach((roomId, level) -> {
			String name = room(fire.rooms, roomId).name();
			boolean any = false;
			for (DetectorRef d : fire.detectors) {
				if (roomId.equals(d.roomId())) {
					out.add(new FireEvent(fire.incident, fire.step, at, level, roomId, name, d.id(), d.simulated()));
					any = true;
				}
			}
			if (!any) {
				out.add(new FireEvent(fire.incident, fire.step, at, level, roomId, name, null, null));
			}
		});
		return store.saveEvents(out);
	}

	private FireState state(long floorId, FloorFire fire, List<FireEvent> newEvents, Instant at) {
		Set<Long> predicted = FireSpread.predicted(fire.levels, fire.rooms::neighbours);
		List<RoomState> rooms = fire.rooms.rooms()
			.stream()
			.map(r -> new RoomState(r.id(), r.name(), xy(r.pos()), name(fire.levels.get(r.id())),
					predicted.contains(r.id())))
			.toList();
		List<DetectorState> detectors = fire.detectors.stream()
			.map(d -> new DetectorState(d.id(), xy(d.pos()), d.roomId(), d.simulated(),
					name(d.roomId() == null ? null : fire.levels.get(d.roomId()))))
			.toList();
		return new FireState(floorId, fire.incident.getId(), fire.running ? "RUNNING" : "STOPPED", fire.step,
				fire.incident.getStepSeconds(), at, rooms, detectors,
				newEvents.stream().map(FireDtos.Event::of).toList());
	}

	private FireState clearState(long floorId, RoomMap map, Instant at) {
		List<RoomState> rooms = map.rooms()
			.stream()
			.map(r -> new RoomState(r.id(), r.name(), xy(r.pos()), name(null), false))
			.toList();
		List<DetectorState> detectors = store.detectors(floorId)
			.stream()
			.map(d -> {
				Pt pos = new Pt(d.getX(), d.getY());
				return new DetectorState(d.getId(), xy(pos), map.roomAt(pos), d.isSimulated(), name(null));
			})
			.toList();
		return new FireState(floorId, null, "NONE", 0, null, at, rooms, detectors, List.of());
	}

	private FireState publish(long floorId, FireState state) {
		messaging.convertAndSend(TOPIC + floorId, state);
		return state;
	}

	private static Place room(RoomMap rooms, long roomId) {
		return rooms.rooms().stream().filter(r -> r.id() == roomId).findFirst().orElseThrow();
	}

	private static String name(Hazard h) {
		return h == null ? "CLEAR" : h.name();
	}

	private static List<Double> xy(Pt p) {
		return List.of(Math.round(p.x() * 100) / 100.0, Math.round(p.y() * 100) / 100.0);
	}

	private static Instant now() {
		return Instant.now().truncatedTo(ChronoUnit.MILLIS);
	}

}

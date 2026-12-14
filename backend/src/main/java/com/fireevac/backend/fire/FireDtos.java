package com.fireevac.backend.fire;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** Formatele JSON ale simulării de incendiu (REST și WebSocket). Totul e SIMULAT, pentru demo. */
public final class FireDtos {

	private FireDtos() {
	}

	/** Corpul pentru POST /api/fire/start (aceleași nume ca parametrii din /api/route). */
	public record StartRequest(@NotNull @Schema(example = "1") Long floorId, @NotNull Long roomId) {
	}

	/** Corpul pentru POST /api/fire/stop și /api/fire/reset. */
	public record FloorRequest(@NotNull @Schema(example = "1") Long floorId) {
	}

	/**
	 * Starea focului pe un etaj, trimisă pe /topic/floor/{floorId} la fiecare pas și întoarsă de REST.
	 * {@code new_events} conține doar evenimentele apărute la pasul curent.
	 */
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	@Schema(description = "Starea incendiului SIMULAT pe un etaj")
	public record FireState(Long floorId,
			@Schema(description = "null dacă pe etaj nu e niciun incendiu") Long incidentId,
			@Schema(description = "NONE, RUNNING, STOPPED") String status, int step, Integer stepSeconds,
			Instant updatedAt, List<RoomState> rooms, List<DetectorState> detectors, List<Event> newEvents) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record RoomState(long id, String name, List<Double> pos,
			@Schema(description = "CLEAR, SMOKE, HEAT sau FIRE") String state,
			@Schema(description = "Neatinsă încă, dar vecină cu o cameră atinsă: focul ajunge aici în pașii următori") boolean predicted) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record DetectorState(long id, List<Double> pos, Long roomId,
			@Schema(description = "true = detector virtual generat pentru simulare (nu e în plan)") boolean simulated,
			@Schema(description = "CLEAR, SMOKE, HEAT sau FIRE") String state) {
	}

	/** Un incendiu (simulat) din istoric. */
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Incident(long id, long floorId, long originRoomId, String originRoom, int stepSeconds, String status,
			Instant startedAt, Instant endedAt) {

		static Incident of(FireIncident i) {
			return new Incident(i.getId(), i.getFloorId(), i.getOriginRoomId(), i.getOriginRoom(), i.getStepSeconds(),
					i.getStatus().name(), i.getStartedAt(), i.getEndedAt());
		}
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Event(long id, long incidentId, int step, Instant at,
			@Schema(description = "SMOKE, HEAT sau FIRE") String type, long roomId, String roomName,
			@Schema(description = "null dacă în cameră nu e detector (schimbarea vine direct din simulare)") Long detectorId,
			Boolean detectorSimulated) {

		static Event of(FireEvent e) {
			return new Event(e.getId(), e.getIncident().getId(), e.getStep(), e.getOccurredAt(), e.getType().name(),
					e.getRoomId(), e.getRoomName(), e.getDetectorId(), e.getDetectorSimulated());
		}
	}

}

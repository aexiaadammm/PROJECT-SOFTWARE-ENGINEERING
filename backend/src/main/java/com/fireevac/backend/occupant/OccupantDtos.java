package com.fireevac.backend.occupant;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fireevac.backend.occupant.OccupantReport.Reason;
import com.fireevac.backend.occupant.OccupantReport.Type;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Formatele JSON pentru rapoartele ocupanților. */
public final class OccupantDtos {

	private OccupantDtos() {
	}

	/**
	 * POST /api/occupants/reports (aceleași nume ca la /api/fire/start). Locul: {@code roomId} sau {@code x}/{@code y}
	 * pe plan; nu e necesar pentru SAFE.
	 */
	public record ReportRequest(
			@NotBlank @Size(max = 36) @Schema(description = "Id anonim de sesiune (UUID generat în browser)") String sessionId,
			@NotNull Long floorId, Long roomId, Double x, Double y, @NotNull Type type,
			@Schema(description = "Doar pentru NEED_HELP") Set<Reason> reasons) {
	}

	/** Un raport, cum îl vede dispeceratul. {@code session_tag} = începutul id-ului anonim (nu id-ul întreg). */
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record ReportView(long id, String sessionTag, long buildingId, long floorId, Long roomId, String roomName,
			List<Double> pos, Type type, Set<Reason> reasons, String status, Instant at) {

		static ReportView of(OccupantReport r) {
			List<Double> pos = r.getX() != null && r.getY() != null ? List.of(r.getX(), r.getY()) : null;
			return new ReportView(r.getId(), tag(r.getSessionId()), r.getBuildingId(), r.getFloorId(), r.getRoomId(),
					r.getRoomName(), pos, r.getType(), r.getReasons(), r.getStatus().name(), r.getCreatedAt());
		}
	}

	/** Un hol (cameră) raportat ca blocat: cât de des și cât de mult crește costul rutei prin el. */
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record BlockedRoom(long roomId, String roomName, int reports, double costFactor, Instant lastAt) {
	}

	/** Holurile blocate de pe un etaj: GET /api/occupants/blocked și /topic/floor/{id}/reports. */
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record BlockedRooms(long floorId, List<BlockedRoom> rooms) {
	}

	/**
	 * Ocupanții unei clădiri pentru dispecerat: /topic/building/{id}/occupants și
	 * GET /api/dispatch/buildings/{id}/occupants. {@code report} = raportul nou care a declanșat mesajul (sau null).
	 */
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record OccupantsUpdate(long buildingId, Instant at, ReportView report,
			@Schema(description = "Ocupanții al căror ultim mesaj e „Am nevoie de ajutor”") List<ReportView> emergencies,
			@Schema(description = "Câți ocupanți au anunțat că sunt în siguranță") int safeCount,
			@Schema(description = "Rapoarte „fum aici” și „drum blocat”, cele mai noi primele") List<ReportView> hazards,
			@Schema(description = "Fiecare ocupant care a trimis ceva: starea și ultimul loc cunoscut") List<OccupantView> occupants) {
	}

	/**
	 * Un ocupant (după id-ul anonim), pentru punctele de pe planul dispeceratului. {@code status}: SAFE, NEED_HELP sau
	 * UNKNOWN (a trimis doar rapoarte de fum / drum blocat). {@code since}: de când e în starea asta (prima cerere de
	 * ajutor de după ultimul „în siguranță”). Locul e ultimul cunoscut, din orice raport cu loc.
	 */
	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record OccupantView(String sessionTag, String status, Long floorId, Long roomId, String roomName,
			List<Double> pos, Set<Reason> reasons, Instant since, Instant lastAt) {
	}

	static String tag(String sessionId) {
		return sessionId.length() <= 8 ? sessionId : sessionId.substring(0, 8);
	}

}

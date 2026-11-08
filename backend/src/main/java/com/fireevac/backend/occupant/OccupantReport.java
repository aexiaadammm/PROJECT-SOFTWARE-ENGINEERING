package com.fireevac.backend.occupant;

import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * Un raport trimis de un ocupant: în siguranță, nevoie de ajutor, fum aici sau drum blocat. Anonim (doar id-ul de
 * sesiune) și neconfirmat. În demo, incendiul e simulat, dar rapoartele vin de la oamenii care folosesc aplicația.
 */
@Entity
@Table(name = "occupant_reports")
public class OccupantReport {

	public enum Type {
		/** „Sunt în siguranță”: ocupantul iese din lista de urgențe. */
		SAFE,
		/** „Am nevoie de ajutor”, cu motive. */
		NEED_HELP,
		/** „Fum aici”. */
		SMOKE_HERE,
		/** „Drum blocat”: holul devine mai „scump” în rutele celorlalți. */
		ROUTE_BLOCKED;

		/** Tipurile care cer un loc (cameră sau punct pe plan). */
		boolean needsPlace() {
			return this != SAFE;
		}
	}

	public enum Reason {
		TRAPPED, INJURED, REDUCED_MOBILITY, SMOKE_IN_ROOM
	}

	public enum Status {
		UNCONFIRMED
	}

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "occupant_reports_seq")
	@SequenceGenerator(name = "occupant_reports_seq", sequenceName = "occupant_reports_seq", allocationSize = 50)
	private Long id;

	@Column(name = "session_id")
	private String sessionId;
	@Column(name = "building_id")
	private long buildingId;
	@Column(name = "floor_id")
	private long floorId;
	@Column(name = "room_id")
	private Long roomId;
	@Column(name = "room_name")
	private String roomName;
	private Double x;
	private Double y;
	@Enumerated(EnumType.STRING)
	private Type type;
	private String reasons;
	@Enumerated(EnumType.STRING)
	private Status status;
	@Column(name = "created_at")
	private Instant createdAt;
	@Column(name = "cleared_at")
	private Instant clearedAt;

	protected OccupantReport() {
	}

	public OccupantReport(String sessionId, long buildingId, long floorId, Long roomId, String roomName, Double x,
			Double y, Type type, Set<Reason> reasons, Instant createdAt) {
		this.sessionId = sessionId;
		this.buildingId = buildingId;
		this.floorId = floorId;
		this.roomId = roomId;
		this.roomName = roomName;
		this.x = x;
		this.y = y;
		this.type = type;
		this.reasons = reasons == null || reasons.isEmpty() ? null
				: reasons.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
		this.status = Status.UNCONFIRMED;
		this.createdAt = createdAt;
	}

	void clear(Instant at) {
		if (clearedAt == null) {
			clearedAt = at;
		}
	}

	public Long getId() {
		return id;
	}

	public String getSessionId() {
		return sessionId;
	}

	public long getBuildingId() {
		return buildingId;
	}

	public long getFloorId() {
		return floorId;
	}

	public Long getRoomId() {
		return roomId;
	}

	public String getRoomName() {
		return roomName;
	}

	public Double getX() {
		return x;
	}

	public Double getY() {
		return y;
	}

	public Type getType() {
		return type;
	}

	public Set<Reason> getReasons() {
		if (reasons == null || reasons.isBlank()) {
			return EnumSet.noneOf(Reason.class);
		}
		return Arrays.stream(reasons.split(","))
			.map(Reason::valueOf)
			.collect(Collectors.toCollection(() -> EnumSet.noneOf(Reason.class)));
	}

	public Status getStatus() {
		return status;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getClearedAt() {
		return clearedAt;
	}

}

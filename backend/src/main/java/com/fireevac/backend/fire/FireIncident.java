package com.fireevac.backend.fire;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/** Un incendiu SIMULAT pe un etaj: unde a pornit, cât de des se extinde și când s-a terminat. */
@Entity
@Table(name = "fire_incidents")
public class FireIncident {

	public enum Status {
		/** Focul se extinde la fiecare pas. */
		RUNNING,
		/** Oprit: nu se mai extinde, dar camerele rămân în starea la care au ajuns. */
		STOPPED,
		/** Resetat: etajul nu mai are foc. */
		RESET
	}

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "fire_incidents_seq")
	@SequenceGenerator(name = "fire_incidents_seq", sequenceName = "fire_incidents_seq", allocationSize = 1)
	private Long id;

	@Column(name = "floor_id")
	private long floorId;
	@Column(name = "origin_room_id")
	private long originRoomId;
	@Column(name = "origin_room")
	private String originRoom;
	@Column(name = "step_seconds")
	private int stepSeconds;
	@Enumerated(EnumType.STRING)
	private Status status;
	@Column(name = "started_at")
	private Instant startedAt;
	@Column(name = "ended_at")
	private Instant endedAt;

	protected FireIncident() {
	}

	public FireIncident(long floorId, long originRoomId, String originRoom, int stepSeconds, Instant startedAt) {
		this.floorId = floorId;
		this.originRoomId = originRoomId;
		this.originRoom = originRoom;
		this.stepSeconds = stepSeconds;
		this.status = Status.RUNNING;
		this.startedAt = startedAt;
	}

	void end(Status status, Instant at) {
		this.status = status;
		if (endedAt == null) {
			endedAt = at;
		}
	}

	public Long getId() {
		return id;
	}

	public long getFloorId() {
		return floorId;
	}

	public long getOriginRoomId() {
		return originRoomId;
	}

	public String getOriginRoom() {
		return originRoom;
	}

	public int getStepSeconds() {
		return stepSeconds;
	}

	public Status getStatus() {
		return status;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getEndedAt() {
		return endedAt;
	}

}

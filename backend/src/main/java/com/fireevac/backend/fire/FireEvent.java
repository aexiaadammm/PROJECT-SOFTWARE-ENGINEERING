package com.fireevac.backend.fire;

import java.time.Instant;

import com.fireevac.backend.route.Hazard;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * Un eveniment SIMULAT: un detector (sau simularea, dacă în cameră nu e detector) semnalează fum, căldură sau foc
 * într-o cameră, la un anumit pas și la o anumită oră. Ordinea evenimentelor permite replay-ul incendiului.
 */
@Entity
@Table(name = "fire_events")
public class FireEvent {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "fire_events_seq")
	@SequenceGenerator(name = "fire_events_seq", sequenceName = "fire_events_seq", allocationSize = 50)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "incident_id")
	private FireIncident incident;

	private int step;
	@Column(name = "occurred_at")
	private Instant occurredAt;
	@Enumerated(EnumType.STRING)
	private Hazard type;
	@Column(name = "room_id")
	private long roomId;
	@Column(name = "room_name")
	private String roomName;
	@Column(name = "detector_id")
	private Long detectorId;
	@Column(name = "detector_simulated")
	private Boolean detectorSimulated;

	protected FireEvent() {
	}

	public FireEvent(FireIncident incident, int step, Instant occurredAt, Hazard type, long roomId, String roomName,
			Long detectorId, Boolean detectorSimulated) {
		this.incident = incident;
		this.step = step;
		this.occurredAt = occurredAt;
		this.type = type;
		this.roomId = roomId;
		this.roomName = roomName;
		this.detectorId = detectorId;
		this.detectorSimulated = detectorSimulated;
	}

	public Long getId() {
		return id;
	}

	public FireIncident getIncident() {
		return incident;
	}

	public int getStep() {
		return step;
	}

	public Instant getOccurredAt() {
		return occurredAt;
	}

	public Hazard getType() {
		return type;
	}

	public long getRoomId() {
		return roomId;
	}

	public String getRoomName() {
		return roomName;
	}

	public Long getDetectorId() {
		return detectorId;
	}

	public Boolean getDetectorSimulated() {
		return detectorSimulated;
	}

}

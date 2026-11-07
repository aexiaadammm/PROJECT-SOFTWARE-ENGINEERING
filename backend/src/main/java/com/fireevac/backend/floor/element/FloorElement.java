package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.SequenceGenerator;

/** Bază pentru orice element desenat pe un etaj (perete, ușă, ieșire...). Coordonatele sunt în metri. */
@MappedSuperclass
public abstract class FloorElement {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "element_seq")
	@SequenceGenerator(name = "element_seq", sequenceName = "element_seq", allocationSize = 100)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "floor_id")
	private Floor floor;

	protected FloorElement() {
	}

	protected FloorElement(Floor floor) {
		this.floor = floor;
	}

	public Long getId() {
		return id;
	}

	public Floor getFloor() {
		return floor;
	}

}

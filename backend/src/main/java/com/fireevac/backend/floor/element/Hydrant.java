package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Hidrant interior. */
@Entity
@Table(name = "hydrants")
public class Hydrant extends PointElement {

	protected Hydrant() {
	}

	public Hydrant(Floor floor, double x, double y, String block) {
		super(floor, x, y, block);
	}

}

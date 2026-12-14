package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Stingător. */
@Entity
@Table(name = "extinguishers")
public class Extinguisher extends PointElement {

	protected Extinguisher() {
	}

	public Extinguisher(Floor floor, double x, double y, String block) {
		super(floor, x, y, block);
	}

}

package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Ieșire din clădire (punct țintă pentru rutele de evacuare). */
@Entity
@Table(name = "exits")
public class Exit extends PointElement {

	protected Exit() {
	}

	public Exit(Floor floor, double x, double y, String block) {
		super(floor, x, y, block);
	}

}

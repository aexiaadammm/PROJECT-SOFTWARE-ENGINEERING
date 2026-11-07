package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Intrare pentru pompieri (punct de start pentru ruta de intrare). */
@Entity
@Table(name = "entrances")
public class Entrance extends PointElement {

	protected Entrance() {
	}

	public Entrance(Floor floor, double x, double y, String block) {
		super(floor, x, y, block);
	}

}

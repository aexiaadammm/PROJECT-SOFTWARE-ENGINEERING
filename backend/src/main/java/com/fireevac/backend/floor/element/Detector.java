package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Detector de incendiu. În demo, starea lui (alarmă sau nu) e SIMULATĂ. */
@Entity
@Table(name = "detectors")
public class Detector extends PointElement {

	protected Detector() {
	}

	public Detector(Floor floor, double x, double y, String block) {
		super(floor, x, y, block);
	}

}

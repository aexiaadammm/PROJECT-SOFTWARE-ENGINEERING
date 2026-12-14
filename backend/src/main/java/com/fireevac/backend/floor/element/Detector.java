package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Detector de incendiu. În demo, starea lui (alarmă sau nu) e SIMULATĂ. Detectoarele {@code simulated} nu sunt în
 * plan: sunt generate câte unul pe cameră pentru simulare, când etajul nu are detectoare desenate.
 */
@Entity
@Table(name = "detectors")
public class Detector extends PointElement {

	private boolean simulated;

	protected Detector() {
	}

	public Detector(Floor floor, double x, double y, String block) {
		this(floor, x, y, block, false);
	}

	public Detector(Floor floor, double x, double y, String block, boolean simulated) {
		super(floor, x, y, block);
		this.simulated = simulated;
	}

	public boolean isSimulated() {
		return simulated;
	}

}

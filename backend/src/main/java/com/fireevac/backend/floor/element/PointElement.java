package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.MappedSuperclass;

/** Simbol punctual: poziție (x, y) + numele blocului CAD din care provine. */
@MappedSuperclass
public abstract class PointElement extends FloorElement {

	private double x;
	private double y;
	private String block;

	protected PointElement() {
	}

	protected PointElement(Floor floor, double x, double y, String block) {
		super(floor);
		this.x = x;
		this.y = y;
		this.block = block;
	}

	public double getX() {
		return x;
	}

	public double getY() {
		return y;
	}

	public String getBlock() {
		return block;
	}

}

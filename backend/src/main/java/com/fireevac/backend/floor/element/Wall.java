package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Segment de perete (x1,y1)-(x2,y2). */
@Entity
@Table(name = "walls")
public class Wall extends FloorElement {

	private double x1;
	private double y1;
	private double x2;
	private double y2;

	protected Wall() {
	}

	public Wall(Floor floor, double x1, double y1, double x2, double y2) {
		super(floor);
		this.x1 = x1;
		this.y1 = y1;
		this.x2 = x2;
		this.y2 = y2;
	}

	public double getX1() {
		return x1;
	}

	public double getY1() {
		return y1;
	}

	public double getX2() {
		return x2;
	}

	public double getY2() {
		return y2;
	}

}

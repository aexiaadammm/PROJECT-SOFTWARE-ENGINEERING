package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Ușă: balamaua, capătul foii închise și capătul arcului de deschidere. */
@Entity
@Table(name = "doors")
public class Door extends FloorElement {

	@Column(name = "hinge_x")
	private double hingeX;
	@Column(name = "hinge_y")
	private double hingeY;
	@Column(name = "closed_x")
	private double closedX;
	@Column(name = "closed_y")
	private double closedY;
	@Column(name = "open_x")
	private double openX;
	@Column(name = "open_y")
	private double openY;
	@Column(name = "width_m")
	private Double widthM;
	private Boolean leafFound;

	protected Door() {
	}

	public Door(Floor floor, double hingeX, double hingeY, double closedX, double closedY, double openX,
			double openY, Double widthM, Boolean leafFound) {
		super(floor);
		this.hingeX = hingeX;
		this.hingeY = hingeY;
		this.closedX = closedX;
		this.closedY = closedY;
		this.openX = openX;
		this.openY = openY;
		this.widthM = widthM;
		this.leafFound = leafFound;
	}

	public double getHingeX() {
		return hingeX;
	}

	public double getHingeY() {
		return hingeY;
	}

	public double getClosedX() {
		return closedX;
	}

	public double getClosedY() {
		return closedY;
	}

	public double getOpenX() {
		return openX;
	}

	public double getOpenY() {
		return openY;
	}

	public Double getWidthM() {
		return widthM;
	}

	public Boolean getLeafFound() {
		return leafFound;
	}

}

package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Scară: dreptunghiul care o încadrează, direcția treptelor și dimensiunile lor. */
@Entity
@Table(name = "stairs")
public class Stair extends FloorElement {

	@Column(name = "min_x")
	private double minX;
	@Column(name = "min_y")
	private double minY;
	@Column(name = "max_x")
	private double maxX;
	@Column(name = "max_y")
	private double maxY;
	private String axis;
	private Integer treads;
	@Column(name = "tread_m")
	private Double treadM;
	private Integer risers;
	@Column(name = "riser_m")
	private Double riserM;
	@Column(name = "note_x")
	private Double noteX;
	@Column(name = "note_y")
	private Double noteY;

	protected Stair() {
	}

	public Stair(Floor floor, double minX, double minY, double maxX, double maxY, String axis, Integer treads,
			Double treadM, Integer risers, Double riserM, Double noteX, Double noteY) {
		super(floor);
		this.minX = minX;
		this.minY = minY;
		this.maxX = maxX;
		this.maxY = maxY;
		this.axis = axis;
		this.treads = treads;
		this.treadM = treadM;
		this.risers = risers;
		this.riserM = riserM;
		this.noteX = noteX;
		this.noteY = noteY;
	}

	public double getMinX() {
		return minX;
	}

	public double getMinY() {
		return minY;
	}

	public double getMaxX() {
		return maxX;
	}

	public double getMaxY() {
		return maxY;
	}

	public String getAxis() {
		return axis;
	}

	public Integer getTreads() {
		return treads;
	}

	public Double getTreadM() {
		return treadM;
	}

	public Integer getRisers() {
		return risers;
	}

	public Double getRiserM() {
		return riserM;
	}

	public Double getNoteX() {
		return noteX;
	}

	public Double getNoteY() {
		return noteY;
	}

}

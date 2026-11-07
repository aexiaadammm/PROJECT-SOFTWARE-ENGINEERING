package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Săgeată de evacuare din plan; direcția (dir) poate lipsi dacă nu a putut fi determinată. */
@Entity
@Table(name = "evacuation_arrows")
public class EvacuationArrow extends PointElement {

	@Column(name = "dir_x")
	private Double dirX;
	@Column(name = "dir_y")
	private Double dirY;

	protected EvacuationArrow() {
	}

	public EvacuationArrow(Floor floor, double x, double y, String block, Double dirX, Double dirY) {
		super(floor, x, y, block);
		this.dirX = dirX;
		this.dirY = dirY;
	}

	public Double getDirX() {
		return dirX;
	}

	public Double getDirY() {
		return dirY;
	}

}

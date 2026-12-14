package com.fireevac.backend.floor.element;

import com.fireevac.backend.floor.Floor;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Cameră: doar eticheta din plan (nume, tip canonic, poziție), fără contur. */
@Entity
@Table(name = "rooms")
public class Room extends FloorElement {

	private String name;
	private String type;
	private double x;
	private double y;

	protected Room() {
	}

	public Room(Floor floor, String name, String type, double x, double y) {
		super(floor);
		this.name = name;
		this.type = type;
		this.x = x;
		this.y = y;
	}

	public String getName() {
		return name;
	}

	public String getType() {
		return type;
	}

	public double getX() {
		return x;
	}

	public double getY() {
		return y;
	}

}

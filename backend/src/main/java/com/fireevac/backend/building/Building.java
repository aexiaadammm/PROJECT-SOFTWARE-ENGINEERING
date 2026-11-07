package com.fireevac.backend.building;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/** Clădire afișată pe hartă (coordonate WGS84). */
@Entity
@Table(name = "buildings")
public class Building {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "buildings_seq")
	@SequenceGenerator(name = "buildings_seq", sequenceName = "buildings_seq", allocationSize = 1)
	private Long id;

	private String name;
	private double latitude;
	private double longitude;

	protected Building() {
	}

	public Building(String name, double latitude, double longitude) {
		this.name = name;
		this.latitude = latitude;
		this.longitude = longitude;
	}

	public Long getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public double getLatitude() {
		return latitude;
	}

	public double getLongitude() {
		return longitude;
	}

}

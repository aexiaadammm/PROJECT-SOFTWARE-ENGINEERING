package com.fireevac.backend.floor;

import com.fireevac.backend.building.Building;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/** Etaj al unei clădiri. Nivelul e unic în clădire (0 = parter, 1 = etaj 1, -1 = subsol). */
@Entity
@Table(name = "floors")
public class Floor {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "floors_seq")
	@SequenceGenerator(name = "floors_seq", sequenceName = "floors_seq", allocationSize = 1)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "building_id")
	private Building building;

	private int level;
	private String name;
	private String title;
	/** Fișierul CAD din care a fost extras planul. */
	private String source;
	@Column(name = "width_m")
	private Double widthM;
	@Column(name = "height_m")
	private Double heightM;
	/** Factorul de scară aplicat la import (unități desen → metri). */
	private Double scaleFactor;

	protected Floor() {
	}

	public Floor(Building building, int level, String name, String title, String source, Double widthM,
			Double heightM, Double scaleFactor) {
		this.building = building;
		this.level = level;
		this.name = name;
		this.title = title;
		this.source = source;
		this.widthM = widthM;
		this.heightM = heightM;
		this.scaleFactor = scaleFactor;
	}

	public Long getId() {
		return id;
	}

	public Building getBuilding() {
		return building;
	}

	public int getLevel() {
		return level;
	}

	public String getName() {
		return name;
	}

	public String getTitle() {
		return title;
	}

	public String getSource() {
		return source;
	}

	public Double getWidthM() {
		return widthM;
	}

	public Double getHeightM() {
		return heightM;
	}

	public Double getScaleFactor() {
		return scaleFactor;
	}

}

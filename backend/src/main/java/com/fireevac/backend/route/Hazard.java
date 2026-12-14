package com.fireevac.backend.route;

/**
 * Pericolul dintr-o cameră (în demo, SIMULAT), în ordinea în care apare: fum → căldură → foc.
 * Ruta evită camerele cu foc și ocolește, dacă se poate, camerele cu fum sau căldură.
 */
public enum Hazard {

	SMOKE(3.0), HEAT(6.0), FIRE(Double.POSITIVE_INFINITY);

	/** De câte ori „costă” un metru prin camera respectivă față de un metru prin spațiu liber. */
	private final double costFactor;

	Hazard(double costFactor) {
		this.costFactor = costFactor;
	}

	public double costFactor() {
		return costFactor;
	}

	/** Starea următoare (focul rămâne foc). */
	public Hazard next() {
		return this == FIRE ? FIRE : values()[ordinal() + 1];
	}

}

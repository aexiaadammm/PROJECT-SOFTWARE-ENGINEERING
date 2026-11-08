package com.fireevac.backend.route;

/** Punct pe plan, în metri ((0,0) = colțul stânga-jos al etajului). */
public record Pt(double x, double y) {

	public double dist(Pt o) {
		return Math.hypot(x - o.x, y - o.y);
	}

}

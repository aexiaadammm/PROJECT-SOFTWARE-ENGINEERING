package com.fireevac.backend.route;

import java.util.List;

/**
 * Ce are nevoie graful de navigare dintr-un etaj, independent de JPA (ca să poată fi testat direct).
 * Toate coordonatele sunt în metri.
 */
public record FloorGeometry(double width, double height, List<Segment> walls, List<DoorGeom> doors,
		List<Box> stairs, List<Place> rooms, List<Place> exits) {

	public record Segment(Pt a, Pt b) {

		public static Segment of(double x1, double y1, double x2, double y2) {
			return new Segment(new Pt(x1, y1), new Pt(x2, y2));
		}

		double length() {
			return a.dist(b);
		}
	}

	/** Ușă: balamaua și capătul canatului închis (linia golului din perete). */
	public record DoorGeom(Pt hinge, Pt closedEnd) {
	}

	/** Dreptunghi aliniat la axe (conturul unei scări). */
	public record Box(double minX, double minY, double maxX, double maxY) {

		Pt center() {
			return new Pt((minX + maxX) / 2, (minY + maxY) / 2);
		}
	}

	/** Cameră sau ieșire: id-ul din baza de date, un nume și poziția. */
	public record Place(long id, String name, Pt pos) {
	}

}

package com.fireevac.backend.route;

/**
 * Zonă prin care ruta nu are voie să treacă (în demo: focul / fumul simulat). Algoritmul nu știe de unde vine
 * zona; mai târziu simularea focului va produce astfel de zone.
 */
public interface BlockedZone {

	boolean contains(Pt p);

	/** Segmentul AB atinge zona? */
	boolean intersects(Pt a, Pt b);

	static BlockedZone circle(double x, double y, double radius) {
		return new Circle(new Pt(x, y), radius);
	}

	/** Zonă circulară. */
	record Circle(Pt center, double radius) implements BlockedZone {

		public Circle {
			if (!(radius > 0)) {
				throw new IllegalArgumentException("Raza zonei blocate trebuie să fie pozitivă");
			}
		}

		@Override
		public boolean contains(Pt p) {
			return center.dist(p) < radius;
		}

		@Override
		public boolean intersects(Pt a, Pt b) {
			return Geom.distToSegment(center, a, b) < radius;
		}
	}

}

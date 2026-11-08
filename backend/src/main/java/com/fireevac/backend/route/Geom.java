package com.fireevac.backend.route;

/** Geometrie 2D minimă pentru graful de navigare. */
final class Geom {

	private Geom() {
	}

	private static double orient(double ax, double ay, double bx, double by, double cx, double cy) {
		return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
	}

	/** Segmentele AB și CD se taie propriu-zis (atingerea într-un capăt nu contează). */
	static boolean crosses(double ax, double ay, double bx, double by, double cx, double cy, double dx, double dy) {
		double d1 = orient(cx, cy, dx, dy, ax, ay);
		double d2 = orient(cx, cy, dx, dy, bx, by);
		double d3 = orient(ax, ay, bx, by, cx, cy);
		double d4 = orient(ax, ay, bx, by, dx, dy);
		return d1 * d2 < 0 && d3 * d4 < 0;
	}

	/** Distanța de la punctul P la segmentul AB. */
	static double distToSegment(double px, double py, double ax, double ay, double bx, double by) {
		double vx = bx - ax;
		double vy = by - ay;
		double len2 = vx * vx + vy * vy;
		double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * vx + (py - ay) * vy) / len2));
		return Math.hypot(px - ax - t * vx, py - ay - t * vy);
	}

	static double distToSegment(Pt p, Pt a, Pt b) {
		return distToSegment(p.x(), p.y(), a.x(), a.y(), b.x(), b.y());
	}

}

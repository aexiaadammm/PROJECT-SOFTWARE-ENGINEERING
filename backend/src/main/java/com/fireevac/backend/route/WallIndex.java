package com.fireevac.backend.route;

import java.util.ArrayList;
import java.util.List;

import com.fireevac.backend.route.FloorGeometry.Segment;

/**
 * Index spațial (grilă uniformă) peste pereți: întrebări rapide „segmentul AB trece printr-un perete?” și
 * „cât de departe e cel mai apropiat perete?”. Imuabil după construcție, deci sigur între cereri concurente.
 */
final class WallIndex {

	private static final double CELL = 1.0;

	private final double[] x1;
	private final double[] y1;
	private final double[] x2;
	private final double[] y2;
	private final double minX;
	private final double minY;
	private final int cols;
	private final int rows;
	private final int[][] cells;

	WallIndex(List<Segment> walls) {
		int n = walls.size();
		x1 = new double[n];
		y1 = new double[n];
		x2 = new double[n];
		y2 = new double[n];
		double mnX = 0, mnY = 0, mxX = 1, mxY = 1;
		for (int i = 0; i < n; i++) {
			Segment s = walls.get(i);
			x1[i] = s.a().x();
			y1[i] = s.a().y();
			x2[i] = s.b().x();
			y2[i] = s.b().y();
			mnX = Math.min(mnX, Math.min(x1[i], x2[i]));
			mnY = Math.min(mnY, Math.min(y1[i], y2[i]));
			mxX = Math.max(mxX, Math.max(x1[i], x2[i]));
			mxY = Math.max(mxY, Math.max(y1[i], y2[i]));
		}
		minX = mnX;
		minY = mnY;
		cols = (int) Math.floor((mxX - mnX) / CELL) + 1;
		rows = (int) Math.floor((mxY - mnY) / CELL) + 1;

		List<List<Integer>> tmp = new ArrayList<>(cols * rows);
		for (int c = 0; c < cols * rows; c++) {
			tmp.add(new ArrayList<>(2));
		}
		for (int i = 0; i < n; i++) {
			int c0 = col(Math.min(x1[i], x2[i])), c1 = col(Math.max(x1[i], x2[i]));
			int r0 = row(Math.min(y1[i], y2[i])), r1 = row(Math.max(y1[i], y2[i]));
			for (int c = c0; c <= c1; c++) {
				for (int r = r0; r <= r1; r++) {
					tmp.get(r * cols + c).add(i);
				}
			}
		}
		cells = new int[cols * rows][];
		for (int c = 0; c < cells.length; c++) {
			cells[c] = tmp.get(c).stream().mapToInt(Integer::intValue).toArray();
		}
	}

	private int col(double x) {
		return Math.max(0, Math.min(cols - 1, (int) Math.floor((x - minX) / CELL)));
	}

	private int row(double y) {
		return Math.max(0, Math.min(rows - 1, (int) Math.floor((y - minY) / CELL)));
	}

	/**
	 * Segmentul AB trece printr-un perete? Pereții aflați la mai puțin de {@code snap} metri de unul din
	 * {@code snapPoints} sunt ignorați: simbolurile de ieșire, etichetele de cameră și scările sunt desenate
	 * adesea chiar peste o linie (ieșirea stă în golul din peretele exterior).
	 */
	boolean blocked(Pt a, Pt b, Pt[] snapPoints, double snap) {
		int c0 = col(Math.min(a.x(), b.x())), c1 = col(Math.max(a.x(), b.x()));
		int r0 = row(Math.min(a.y(), b.y())), r1 = row(Math.max(a.y(), b.y()));
		for (int c = c0; c <= c1; c++) {
			for (int r = r0; r <= r1; r++) {
				for (int i : cells[r * cols + c]) {
					if (Geom.crosses(a.x(), a.y(), b.x(), b.y(), x1[i], y1[i], x2[i], y2[i])
							&& !nearAny(i, snapPoints, snap)) {
						return true;
					}
				}
			}
		}
		return false;
	}

	boolean blocked(Pt a, Pt b) {
		return blocked(a, b, null, 0);
	}

	private boolean nearAny(int wall, Pt[] points, double snap) {
		if (points == null) {
			return false;
		}
		for (Pt p : points) {
			if (p != null && Geom.distToSegment(p.x(), p.y(), x1[wall], y1[wall], x2[wall], y2[wall]) < snap) {
				return true;
			}
		}
		return false;
	}

	/** Distanța până la cel mai apropiat perete, plafonată la {@code maxR}. */
	double clearance(Pt p, double maxR) {
		double best = maxR;
		int c0 = col(p.x() - maxR), c1 = col(p.x() + maxR);
		int r0 = row(p.y() - maxR), r1 = row(p.y() + maxR);
		for (int c = c0; c <= c1; c++) {
			for (int r = r0; r <= r1; r++) {
				for (int i : cells[r * cols + c]) {
					best = Math.min(best, Geom.distToSegment(p.x(), p.y(), x1[i], y1[i], x2[i], y2[i]));
				}
			}
		}
		return best;
	}

}

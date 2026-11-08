package com.fireevac.backend.fire;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

import com.fireevac.backend.route.Hazard;

/**
 * Regulile (SIMULATE, deterministe) după care se extinde focul, la fiecare pas:
 * <ol>
 * <li>fiecare cameră atinsă avansează o stare: fum → căldură → foc (focul rămâne foc);</li>
 * <li>fiecare cameră care era deja în flăcări la începutul pasului umple de fum camerele vecine încă neatinse.</li>
 * </ol>
 * „Vecine” înseamnă legate printr-o ușă sau fără perete între ele ({@link com.fireevac.backend.route.RoomMap}),
 * deci focul nu trece prin pereți.
 */
final class FireSpread {

	private FireSpread() {
	}

	/**
	 * Un pas al simulării.
	 * @param levels starea curentă (camerele neatinse lipsesc)
	 * @return schimbările, în ordinea id-urilor camerelor: camera → noua stare
	 */
	static Map<Long, Hazard> step(Map<Long, Hazard> levels, Function<Long, Set<Long>> neighbours) {
		Map<Long, Hazard> changes = new TreeMap<>();
		for (Map.Entry<Long, Hazard> e : new TreeMap<>(levels).entrySet()) {
			Hazard now = e.getValue();
			if (now != Hazard.FIRE) {
				changes.put(e.getKey(), now.next());
			}
			else {
				for (long n : neighbours.apply(e.getKey())) {
					if (!levels.containsKey(n)) {
						changes.put(n, Hazard.SMOKE);
					}
				}
			}
		}
		return new LinkedHashMap<>(changes);
	}

	/** Camerele PREZISE: încă neatinse, dar vecine cu o cameră atinsă — acolo ajunge focul în pașii următori. */
	static Set<Long> predicted(Map<Long, Hazard> levels, Function<Long, Set<Long>> neighbours) {
		Set<Long> out = new TreeSet<>();
		for (long room : levels.keySet()) {
			Collection<Long> next = neighbours.apply(room);
			for (long n : next) {
				if (!levels.containsKey(n)) {
					out.add(n);
				}
			}
		}
		return out;
	}

}

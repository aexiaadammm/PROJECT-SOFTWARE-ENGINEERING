package com.fireevac.backend.route;

import java.util.Map;

/**
 * O sursă de costuri pe camere pentru calculul rutei: focul simulat (fum, căldură, foc) și rapoartele ocupanților
 * („drum blocat”). Factorul e cât „costă” un metru prin cameră față de unul liber: 1 = liber, ∞ = blocat.
 * Camerele care lipsesc din hartă sunt libere; factorii din mai multe surse se înmulțesc.
 */
public interface RoomCostSource {

	Map<Long, Double> roomCostFactors(long floorId);

}

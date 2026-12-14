package com.fireevac.backend.route;

import java.util.Map;

/** Starea camerelor atinse de foc pe un etaj (în demo, SIMULATĂ); camerele libere lipsesc din hartă. */
public interface RoomHazardSource {

	Map<Long, Hazard> roomHazards(long floorId);

}

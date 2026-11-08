package com.fireevac.backend.route;

import java.util.Map;

/** Sursa pericolelor pe camere pentru un etaj (simularea incendiului). Camerele care lipsesc din hartă sunt libere. */
public interface RoomHazards {

	Map<Long, Hazard> roomHazards(long floorId);

}

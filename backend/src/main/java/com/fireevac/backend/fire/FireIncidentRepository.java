package com.fireevac.backend.fire;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FireIncidentRepository extends JpaRepository<FireIncident, Long> {

	java.util.List<FireIncident> findTop20ByFloorIdOrderByStartedAtDescIdDesc(long floorId);

}

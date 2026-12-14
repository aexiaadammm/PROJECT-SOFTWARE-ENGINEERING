package com.fireevac.backend.occupant;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface OccupantReportRepository extends JpaRepository<OccupantReport, Long> {

	/** Rapoartele active (neînchise) ale unei clădiri, în ordinea în care au venit. */
	List<OccupantReport> findByBuildingIdAndClearedAtIsNullOrderByCreatedAtAscIdAsc(long buildingId);

	/** Rapoartele active de un anumit tip de pe un etaj, mai noi decât {@code since}. */
	List<OccupantReport> findByFloorIdAndTypeAndClearedAtIsNullAndCreatedAtAfter(long floorId, OccupantReport.Type type,
			Instant since);

	@Transactional
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update OccupantReport r set r.clearedAt = :at where r.floorId = :floorId and r.clearedAt is null")
	int clearFloor(long floorId, Instant at);

}

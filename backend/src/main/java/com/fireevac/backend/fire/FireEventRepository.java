package com.fireevac.backend.fire;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FireEventRepository extends JpaRepository<FireEvent, Long> {

	/** Evenimentele unui incendiu, în ordinea în care s-au produs. */
	List<FireEvent> findByIncidentIdOrderByStepAscIdAsc(Long incidentId);

}

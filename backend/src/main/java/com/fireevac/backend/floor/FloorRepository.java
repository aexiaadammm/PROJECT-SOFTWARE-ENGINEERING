package com.fireevac.backend.floor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface FloorRepository extends JpaRepository<Floor, Long> {

	List<Floor> findByBuildingIdOrderByLevelAsc(Long buildingId);

	List<Floor> findByBuildingIdInOrderByLevelAsc(Collection<Long> buildingIds);

	Optional<Floor> findByBuildingIdAndLevel(Long buildingId, int level);

	/** Id-ul clădirii unui etaj, fără a încărca etajul. */
	@Query("select f.building.id from Floor f where f.id = :floorId")
	Optional<Long> findBuildingId(Long floorId);

	/**
	 * Șterge etajul direct în DB; pereții, ușile etc. se șterg prin ON DELETE CASCADE.
	 * Sesiunea Hibernate e golită după ștergere, ca elementele vechi încărcate în aceeași
	 * tranzacție să nu mai indice spre etajul șters.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from Floor f where f.id = :id")
	void deleteWithElements(Long id);

}

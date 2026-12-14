package com.fireevac.backend.floor.element;

import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Repository comun pentru toate tipurile de elemente de plan (au aceeași formă: aparțin unui etaj).
 * Ștergerea se face în baza de date, prin ON DELETE CASCADE când se șterge etajul.
 */
@Repository
public class FloorElementRepository {

	@PersistenceContext
	private EntityManager em;

	/** Elementele unui etaj, în ordinea în care au fost importate. */
	public <T extends FloorElement> List<T> findByFloorId(Class<T> type, Long floorId) {
		String jpql = "select e from " + type.getSimpleName() + " e where e.floor.id = :floorId order by e.id";
		return em.createQuery(jpql, type).setParameter("floorId", floorId).getResultList();
	}

	public void saveAll(Collection<? extends FloorElement> elements) {
		elements.forEach(em::persist);
	}

}

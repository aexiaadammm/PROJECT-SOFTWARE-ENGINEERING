package com.fireevac.backend.building;

import org.springframework.data.jpa.repository.JpaRepository;

public interface BuildingRepository extends JpaRepository<Building, Long> {

	boolean existsByName(String name);

}

package com.fireevac.backend.seed;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fireevac.backend.building.Building;
import com.fireevac.backend.building.BuildingService;
import com.fireevac.backend.floor.FloorImportResultDto;
import com.fireevac.backend.floor.FloorPlanDto;
import com.fireevac.backend.floor.FloorService;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;

/**
 * La pornire creează „Clădire demo A” și îi importă etajele din data/sarmis/&lt;etaj&gt;/floor.json
 * (generate cu tools/dxf_to_floor.py). Nu face nimic dacă clădirea există deja; etajele ale căror
 * fișiere lipsesc sunt sărite (cu un avertisment în log). Totul într-o singură tranzacție.
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {

	public static final String BUILDING_NAME = "Clădire demo A";
	public static final double LATITUDE = 44.4355;
	public static final double LONGITUDE = 26.0482;

	private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

	private final BuildingService buildings;
	private final FloorService floors;
	private final ObjectMapper json;
	private final Validator validator;
	private final TransactionTemplate tx;
	private final boolean enabled;
	private final Path dataDir;
	private final List<String> floorKeys;

	public DemoDataSeeder(BuildingService buildings, FloorService floors, ObjectMapper json, Validator validator,
			TransactionTemplate tx, @Value("${fireevac.seed.enabled:true}") boolean enabled,
			@Value("${fireevac.seed.data-dir:../data/sarmis}") String dataDir,
			@Value("${fireevac.seed.floors:parter,etaj1}") List<String> floorKeys) {
		this.buildings = buildings;
		this.floors = floors;
		this.json = json;
		this.validator = validator;
		this.tx = tx;
		this.enabled = enabled;
		this.dataDir = Path.of(dataDir);
		this.floorKeys = floorKeys;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (enabled) {
			seed(dataDir, floorKeys);
		}
	}

	/** @return true dacă a creat clădirea, false dacă exista deja. */
	public boolean seed(Path dir, List<String> keys) {
		Boolean created = tx.execute(status -> {
			if (buildings.existsByName(BUILDING_NAME)) {
				log.info("Seed: „{}” există deja în DB, nu import nimic.", BUILDING_NAME);
				return false;
			}
			Building b = buildings.create(BUILDING_NAME, LATITUDE, LONGITUDE);
			log.info("Seed: am creat „{}” (id {}) la {}, {}", BUILDING_NAME, b.getId(), LATITUDE, LONGITUDE);
			for (String key : keys) {
				Path file = dir.resolve(key.trim()).resolve("floor.json");
				if (!Files.isRegularFile(file)) {
					log.warn("Seed: lipsește {} — etajul „{}” nu e importat (generează-l cu tools/dxf_to_floor.py).",
							file.toAbsolutePath().normalize(), key);
					continue;
				}
				FloorImportResultDto r = floors.importFloor(b.getId(), read(file));
				log.info("Seed: etajul „{}” (nivel {}, id {}) importat: {}", r.name(), r.level(), r.id(), r.counts());
			}
			return true;
		});
		return Boolean.TRUE.equals(created);
	}

	private FloorPlanDto read(Path file) {
		try {
			FloorPlanDto plan = json.readValue(file.toFile(), FloorPlanDto.class);
			Set<ConstraintViolation<FloorPlanDto>> errors = validator.validate(plan);
			if (!errors.isEmpty()) {
				throw new ConstraintViolationException("Fișier invalid: " + file, errors);
			}
			return plan;
		}
		catch (IOException e) {
			throw new IllegalStateException("Nu pot citi " + file, e);
		}
	}

}

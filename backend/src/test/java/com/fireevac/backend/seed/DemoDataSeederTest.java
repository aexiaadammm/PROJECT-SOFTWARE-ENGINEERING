package com.fireevac.backend.seed;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.fireevac.backend.building.BuildingDto;
import com.fireevac.backend.building.BuildingService;
import com.fireevac.backend.floor.FloorService;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DemoDataSeederTest {

	@Autowired
	DemoDataSeeder seeder;

	@Autowired
	BuildingService buildings;

	@Autowired
	FloorService floors;

	@TempDir
	Path dataDir;

	@Test
	void createsDemoBuildingImportsExistingFloorsAndRunsOnlyOnce() throws Exception {
		// doar parterul există; etaj1 lipsește și trebuie sărit fără eroare
		Path parter = Files.createDirectories(dataDir.resolve("parter"));
		Files.writeString(parter.resolve("floor.json"),
				new ClassPathResource("fixtures/floor-small.json").getContentAsString(StandardCharsets.UTF_8));

		assertThat(seeder.seed(dataDir, List.of("parter", "etaj1"))).isTrue();

		List<BuildingDto> demo = buildings.findAll()
			.stream()
			.filter(b -> b.name().equals(DemoDataSeeder.BUILDING_NAME))
			.toList();
		assertThat(demo).hasSize(1);
		BuildingDto b = demo.get(0);
		assertThat(b.latitude()).isEqualTo(44.4355);
		assertThat(b.longitude()).isEqualTo(26.0482);
		assertThat(b.floors()).hasSize(1);
		assertThat(b.floors().get(0).name()).isEqualTo("parter");
		assertThat(floors.getPlan(b.floors().get(0).id()).walls()).hasSize(3);

		// a doua pornire: clădirea există deja -> nu se dublează nimic
		assertThat(seeder.seed(dataDir, List.of("parter", "etaj1"))).isFalse();
		assertThat(buildings.findAll().stream().filter(x -> x.name().equals(DemoDataSeeder.BUILDING_NAME)))
			.hasSize(1);
	}

}

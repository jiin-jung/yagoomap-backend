package com.study.yagoomap.domain.place.service;

import com.study.yagoomap.domain.place.repository.PlaceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:yagoomap-seeder-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "yagoomap.seed.csv.enabled=true"
})
class PlaceSeederCsvTest {

    @Autowired
    private PlaceSeeder placeSeeder;
    @Autowired
    private PlaceService placeService;
    @Autowired
    private PlaceRepository placeRepository;

    @Test
    void reseedingDoesNotRestoreDeletedPlaces() {
        long total = placeRepository.count();
        long active = placeRepository.countByStatus("ACTIVE");
        assertThat(active).isPositive();
        placeService.deletePlace(placeRepository.findByStatus("ACTIVE").getFirst().getId());

        placeSeeder.seed();
        placeSeeder.seed();

        assertThat(placeRepository.count()).isEqualTo(total);
        assertThat(placeRepository.countByStatus("ACTIVE")).isEqualTo(active - 1);
    }

    @Test
    void seedsInactiveCsvRowsOnlyOnce() {
        assertThat(placeRepository.findByStatus("INACTIVE"))
                .filteredOn(place -> "테스트 휴업펍".equals(place.getName()))
                .hasSize(1);

        placeSeeder.seed();

        assertThat(placeRepository.findByStatus("INACTIVE"))
                .filteredOn(place -> "테스트 휴업펍".equals(place.getName()))
                .hasSize(1);
    }
}

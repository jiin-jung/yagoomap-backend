package com.study.yagoomap.global.config;

import com.study.yagoomap.YagoomapApplication;
import com.study.yagoomap.domain.game.service.GameSyncService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.mysql.MySQLContainer;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;

class FlywayMySqlTest {

    @BeforeEach
    void requireDocker() {
        boolean dockerAvailable = DockerClientFactory.instance().isDockerAvailable();
        if ("true".equalsIgnoreCase(System.getenv("CI")) || "true".equalsIgnoreCase(System.getenv("GITHUB_ACTIONS"))) {
            assertThat(dockerAvailable).as("Docker is required for the MySQL migration tests in CI").isTrue();
        }
        assumeTrue(dockerAvailable, "Docker is unavailable, skipping the MySQL migration tests");
    }

    @Test
    void migratesEmptyDatabaseBeforeHibernateValidationAndPlaceSeeding() {
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            try (var app = start(mysql, "--yagoomap.seed.csv.enabled=true")) {
                JdbcTemplate jdbc = app.getBean(JdbcTemplate.class);
                assertThat(app.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
                assertThat(app.getBean(Flyway.class).getConfiguration().isBaselineOnMigrate()).isFalse();
                assertThat(migrationType(jdbc, "1")).isEqualTo("SQL");
                assertThat(migrationType(jdbc, "2")).isEqualTo("SQL");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM places", Long.class)).isPositive();
            }
        }
    }

    @Test
    void baselinesHibernateManagedDatabaseAtVersionOneAndPreservesData() {
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            var existingDatabase = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            // 최신 엔티티로 초기화하면 V2 테이블까지 생기므로 기존 V1 스키마만 준비한다.
            new ResourceDatabasePopulator(new ClassPathResource("db/migration/V1__init.sql")).execute(existingDatabase);
            new JdbcTemplate(existingDatabase).update("""
                    INSERT INTO places (id, name, distance_meters, latitude, longitude, rating, review_count, team_id)
                    VALUES (42, '기존 응원 가게', 10, 37.5, 127.0, 4.5, 3, 1)
                    """);
            try (var app = start(mysql, "--spring.flyway.baseline-on-migrate=true")) {
                JdbcTemplate jdbc = app.getBean(JdbcTemplate.class);
                assertThat(migrationType(jdbc, "1")).isEqualTo("BASELINE");
                assertThat(migrationType(jdbc, "2")).isEqualTo("SQL");
                assertThat(jdbc.queryForObject("SELECT name FROM places WHERE id = 42", String.class))
                        .isEqualTo("기존 응원 가게");
            }
        }
    }

    private String migrationType(JdbcTemplate jdbc, String version) {
        return jdbc.queryForObject(
                "SELECT type FROM flyway_schema_history WHERE version = ? AND success = 1", String.class, version);
    }

    private ConfigurableApplicationContext start(MySQLContainer mysql, String... overrides) {
        List<String> args = new ArrayList<>(List.of(
                "--spring.datasource.url=" + mysql.getJdbcUrl(),
                "--spring.datasource.username=" + mysql.getUsername(),
                "--spring.datasource.password=" + mysql.getPassword(),
                "--spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
                "--server.port=0",
                "--logging.config=classpath:logback-mysql-test.xml"));
        args.addAll(List.of(overrides));
        return new SpringApplicationBuilder(YagoomapApplication.class)
                .profiles("prod")
                .initializers(context -> context.getBeanFactory()
                        .registerSingleton("gameSyncService", mock(GameSyncService.class)))
                .run(args.toArray(String[]::new));
    }
}

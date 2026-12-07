package com.github.marcel615.quantpilot.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "spring.flyway.locations=classpath:db/migration,classpath:db/test-migration")
@ActiveProfiles("postgres")
@Testcontainers
class PostgresPersistenceTest {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17")
            .withUsername("quantpilot");

    @Autowired
    private Flyway flyway;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactions;

    @Test
    void appliesVersionedMigrationAndReadsCommittedDataThroughJpa() {
        assertThat(flyway.info().applied())
                .anySatisfy(migration -> {
                    assertThat(migration.getScript()).isEqualTo("V1__create_quantpilot_schema.sql");
                    assertThat(migration.getState().isApplied()).isTrue();
                });

        UUID id = UUID.randomUUID();
        transactions.executeWithoutResult(status -> entityManager.persist(new PersistenceProbe(id, "stored")));

        // An existing quantpilot schema matches the database user on subsequent startups.
        assertThat(flyway.migrate().migrationsExecuted).isZero();

        String saved = transactions.execute(status -> entityManager.find(PersistenceProbe.class, id).value());

        assertThat(saved).isEqualTo("stored");
    }
}

@Entity
@Table(name = "persistence_probe")
class PersistenceProbe {
    @Id
    private UUID id;

    @Column(name = "probe_value", nullable = false, columnDefinition = "text")
    private String value;

    protected PersistenceProbe() {
    }

    PersistenceProbe(UUID id, String value) {
        this.id = id;
        this.value = value;
    }

    String value() {
        return value;
    }
}

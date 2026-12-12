package com.epam.gymcrm.workload.infrastructure.persistence;

import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.mongo.DataMongoTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexField;
import org.springframework.data.mongodb.core.query.Query;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The repository against a real MongoDB. Testcontainers starts a MongoDB in a Docker container for the tests and
 * removes it afterwards; {@code @ServiceConnection} gives Spring Boot the container's address. If Docker is not
 * running, the tests are skipped ({@code disabledWithoutDocker}) instead of failing the build.
 * <p>
 * {@code @DataMongoTest} starts only the MongoDB part of Spring, so the repository is added with {@code @Import}.
 * The index creation is switched on here, as it is in the running service, to check the index.
 * The collection is emptied before each test (not dropped, a dropped collection loses its indexes).
 */
@Testcontainers(disabledWithoutDocker = true)
@DataMongoTest(properties = "spring.data.mongodb.auto-index-creation=true")
@Import(MongoTrainerWorkloadRepository.class)
class MongoTrainerWorkloadRepositoryIntegrationTest {

    private static final String USERNAME = "ivan.petrov";
    private static final YearMonth DECEMBER_2026 = YearMonth.of(2026, 12);
    private static final TrainerWorkload EMPTY = TrainerWorkload.of(USERNAME, "Ivan", "Petrov", true);

    @Container
    @ServiceConnection
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:8.0");

    @Autowired
    private MongoTrainerWorkloadRepository repository;
    @Autowired
    private MongoTemplate mongoTemplate;

    @BeforeEach
    void emptyTheCollection() {
        mongoTemplate.remove(new Query(), TrainerWorkloadDocument.class);
    }

    @Test
    void indexOnFirstAndLastNameIsCreated() {
        assertThat(mongoTemplate.indexOps(TrainerWorkloadDocument.class).getIndexInfo())
                .anySatisfy(index -> {
                    assertThat(index.getName()).isEqualTo(TrainerWorkloadDocument.NAME_INDEX);
                    assertThat(index.getIndexFields()).extracting(IndexField::getKey)
                            .containsExactly("firstName", "lastName");
                });
    }

    @Test
    void unknownTrainerIsNotFound() {
        assertThat(repository.findByUsername(USERNAME)).isEmpty();
    }

    @Test
    void newTrainerIsStoredAndReadBack() {
        TrainerWorkload saved = repository.compute(USERNAME, current -> EMPTY.addMinutes(DECEMBER_2026, 60));

        assertThat(repository.findByUsername(USERNAME)).contains(saved);
    }

    @Test
    void secondChangeUpdatesTheSameDocument() {
        repository.compute(USERNAME, current -> current.orElse(EMPTY).addMinutes(DECEMBER_2026, 60));
        repository.compute(USERNAME, current -> current.orElse(EMPTY).addMinutes(DECEMBER_2026, 30));

        assertThat(mongoTemplate.count(new Query(), TrainerWorkloadDocument.class)).isEqualTo(1);
        assertThat(repository.findByUsername(USERNAME).orElseThrow().minutesIn(DECEMBER_2026)).isEqualTo(90);
    }

    @Test
    void documentHasTheStructureAndTypesOfTheTask() {
        repository.compute(USERNAME, current -> EMPTY.addMinutes(DECEMBER_2026, 90));

        Document raw = mongoTemplate.getCollection(TrainerWorkloadDocument.COLLECTION).find().first();

        assertThat(raw).isNotNull();
        assertThat(raw.get("_id")).isEqualTo(USERNAME);
        assertThat(raw.get("firstName")).isEqualTo("Ivan");
        assertThat(raw.get("lastName")).isEqualTo("Petrov");
        assertThat(raw.get("status")).isEqualTo(true);
        List<Document> years = raw.getList("years", Document.class);
        assertThat(years.get(0).get("year")).isEqualTo(2026);
        List<Document> months = years.get(0).getList("months", Document.class);
        assertThat(months.get(0).get("month")).isEqualTo(12);
        assertThat(months.get(0).get("trainingSummaryDuration")).isEqualTo(90);
    }

    @Test
    void parallelChangesOfOneTrainerAreNotLost() throws Exception {
        int changes = 100;
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < changes; i++) {
                results.add(pool.submit(() -> repository.compute(USERNAME,
                        current -> current.orElse(EMPTY).addMinutes(DECEMBER_2026, 1))));
            }
            for (Future<?> result : results) {
                // get() throws if a change failed, for example after too many conflicts
                result.get();
            }
        }

        assertThat(repository.findByUsername(USERNAME).orElseThrow().minutesIn(DECEMBER_2026)).isEqualTo(changes);
    }
}

package com.epam.gymcrm.workload.infrastructure.persistence;

import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryTrainerWorkloadRepositoryTest {

    private static final YearMonth DECEMBER_2026 = YearMonth.of(2026, 12);
    private static final TrainerWorkload EMPTY = TrainerWorkload.of("ivan.petrov", "Ivan", "Petrov", true);

    private final InMemoryTrainerWorkloadRepository repository = new InMemoryTrainerWorkloadRepository();

    @Test
    void unknownTrainerIsEmpty() {
        assertThat(repository.findByUsername("ivan.petrov")).isEmpty();
    }

    @Test
    void computeGetsNothingForANewTrainerAndStoresTheResult() {
        TrainerWorkload saved = repository.compute("ivan.petrov", current -> {
            assertThat(current).isEmpty();
            return EMPTY.addMinutes(DECEMBER_2026, 60);
        });

        assertThat(repository.findByUsername("ivan.petrov")).contains(saved);
    }

    @Test
    void computeGetsTheStoredWorkload() {
        repository.compute("ivan.petrov", current -> EMPTY.addMinutes(DECEMBER_2026, 60));

        TrainerWorkload saved = repository.compute("ivan.petrov",
                current -> current.orElseThrow().addMinutes(DECEMBER_2026, 30));

        assertThat(saved.minutesIn(DECEMBER_2026)).isEqualTo(90);
    }

    @Test
    void parallelChangesOfOneTrainerAreNotLost() {
        int changes = 200;
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < changes; i++) {
                pool.submit(() -> repository.compute("ivan.petrov",
                        current -> current.orElse(EMPTY).addMinutes(DECEMBER_2026, 1)));
            }
        }

        assertThat(repository.findByUsername("ivan.petrov").orElseThrow().minutesIn(DECEMBER_2026))
                .isEqualTo(changes);
    }
}

package com.epam.gymcrm.workload.component;

import com.epam.gymcrm.workload.application.port.out.TrainerWorkloadRepository;
import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import com.epam.gymcrm.workload.infrastructure.persistence.InMemoryTrainerWorkloadRepository;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * The storage of the component scenarios: the workloads are kept in memory, and a scenario can make the storage
 * unavailable. Then every call throws {@link DataAccessResourceFailureException}, the exception Spring Data throws
 * when MongoDB cannot be reached, so the service reacts as it would to a real database failure.
 * <p>
 * It also counts the saved changes and the failed changes. The Kafka listener works in its own thread, so a step
 * waits on these counters to know that the records it sent have been processed.
 * The Kafka listener and the test thread use it at the same time, so every field is thread-safe.
 */
public class SwitchableTrainerWorkloadRepository implements TrainerWorkloadRepository {

    private volatile InMemoryTrainerWorkloadRepository workloads = new InMemoryTrainerWorkloadRepository();
    private volatile boolean unavailable;
    private final AtomicInteger savedChanges = new AtomicInteger();
    private final AtomicInteger failedChanges = new AtomicInteger();

    @Override
    public Optional<TrainerWorkload> findByUsername(String username) {
        failIfUnavailable();
        return workloads.findByUsername(username);
    }

    @Override
    public TrainerWorkload compute(String username, Function<Optional<TrainerWorkload>, TrainerWorkload> change) {
        if (unavailable) {
            failedChanges.incrementAndGet();
        }
        failIfUnavailable();
        TrainerWorkload saved = workloads.compute(username, change);
        savedChanges.incrementAndGet();
        return saved;
    }

    /** Empty storage, available, counters at zero: the state at the start of every scenario. */
    public void reset() {
        workloads = new InMemoryTrainerWorkloadRepository();
        unavailable = false;
        savedChanges.set(0);
        failedChanges.set(0);
    }

    /** From now on every call fails as if the database were down. */
    public void makeUnavailable() {
        unavailable = true;
    }

    /** How many changes were saved since the last {@link #reset()}. */
    public int savedChanges() {
        return savedChanges.get();
    }

    /** How many changes failed because the storage was unavailable, since the last {@link #reset()}. */
    public int failedChanges() {
        return failedChanges.get();
    }

    private void failIfUnavailable() {
        if (unavailable) {
            throw new DataAccessResourceFailureException("The workload storage is switched off by the test");
        }
    }
}

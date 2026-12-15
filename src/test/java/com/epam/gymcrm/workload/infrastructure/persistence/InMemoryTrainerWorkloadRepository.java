package com.epam.gymcrm.workload.infrastructure.persistence;

import com.epam.gymcrm.workload.application.port.out.TrainerWorkloadRepository;
import com.epam.gymcrm.workload.domain.model.TrainerWorkload;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * A test double of the repository: keeps the workloads in memory, in a map from username to workload, so a test
 * that is not about the database needs no MongoDB. It lives in the test sources only; the service stores its data
 * in MongoDB ({@link MongoTrainerWorkloadRepository}). ConcurrentHashMap.compute locks one key while the change
 * runs, so updates of the same trainer from parallel threads happen one after another, like the version check
 * does in the real repository.
 */
public class InMemoryTrainerWorkloadRepository implements TrainerWorkloadRepository {

    private final Map<String, TrainerWorkload> workloads = new ConcurrentHashMap<>();

    @Override
    public Optional<TrainerWorkload> findByUsername(String username) {
        return Optional.ofNullable(workloads.get(username));
    }

    @Override
    public TrainerWorkload compute(String username,
                                   Function<Optional<TrainerWorkload>, TrainerWorkload> change) {
        return workloads.compute(username, (key, current) -> change.apply(Optional.ofNullable(current)));
    }
}

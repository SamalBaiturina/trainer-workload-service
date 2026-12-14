package com.epam.gymcrm.workload.infrastructure.persistence;

import com.epam.gymcrm.workload.application.port.out.TrainerWorkloadRepository;
import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Keeps the workloads in memory, in a map from username to workload. The data is lost when
 * the service stops. ConcurrentHashMap.compute locks one key while the change runs, so updates
 * of the same trainer from parallel requests happen one after another.
 */
@Repository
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

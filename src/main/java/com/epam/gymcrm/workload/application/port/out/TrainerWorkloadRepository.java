package com.epam.gymcrm.workload.application.port.out;

import com.epam.gymcrm.workload.domain.model.TrainerWorkload;

import java.util.Optional;
import java.util.function.Function;

/** Storage of the trainers' workloads, keyed by the trainer's username. */
public interface TrainerWorkloadRepository {

    /** The workload of the trainer, empty if the trainer has none yet. */
    Optional<TrainerWorkload> findByUsername(String username);

    /**
     * Changes the workload of one trainer and stores the result. The change gets the current
     * workload (empty for a new trainer) and returns the new one. It runs atomically: no other
     * change of the same trainer can run in between, so two updates never overwrite each other.
     *
     * @return the stored workload
     */
    TrainerWorkload compute(String username, Function<Optional<TrainerWorkload>, TrainerWorkload> change);
}

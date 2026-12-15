package com.epam.gymcrm.workload.infrastructure.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * The Spring Data repository of the workload documents; its id is the trainer's username.
 * Spring Data builds the implementation (findById, save...) at startup, nothing to write by hand.
 * Only {@link MongoTrainerWorkloadRepository} uses it.
 */
public interface TrainerWorkloadMongoRepository extends MongoRepository<TrainerWorkloadDocument, String> {
}

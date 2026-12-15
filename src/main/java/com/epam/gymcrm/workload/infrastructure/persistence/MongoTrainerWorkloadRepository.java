package com.epam.gymcrm.workload.infrastructure.persistence;

import com.epam.gymcrm.workload.application.port.out.TrainerWorkloadRepository;
import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/**
 * Keeps the workloads in MongoDB, one document per trainer, found by username (the document's {@code _id}).
 * It replaces the in-memory repository, so the data survives a restart of the service.
 * <p>
 * <b>Parallel changes.</b> A change is "read the document, change it, save it": two of them for the same trainer
 * could read the same minutes and the second save would erase the first. To prevent it every document has a
 * {@code version}. A save says "write this only if the version in the database is still the one I read".
 * If someone saved in between, Spring Data throws {@link OptimisticLockingFailureException} and the change is
 * made again on the fresh document. A trainer who is saved for the first time by two changes at once gives a
 * {@link DuplicateKeyException} for the second one, which is handled the same way. After {@link #MAX_ATTEMPTS}
 * failed tries {@link ConcurrentWorkloadUpdateException} is thrown. (In this system the records of one trainer
 * come through one Kafka partition one by one, so such conflicts are rare.)
 * <p>
 * Other database errors (the database is not reachable, a timeout) are not caught: Spring turns them into a
 * {@link org.springframework.dao.DataAccessException} and the caller decides what to do.
 * <p>
 * Logging: every read and save is logged at DEBUG (the operation level); a conflict is a WARN.
 */
@Repository
public class MongoTrainerWorkloadRepository implements TrainerWorkloadRepository {

    /** How many times a change is tried before it is given up. */
    static final int MAX_ATTEMPTS = 10;

    private static final Logger log = LoggerFactory.getLogger(MongoTrainerWorkloadRepository.class);

    private final TrainerWorkloadMongoRepository mongo;

    public MongoTrainerWorkloadRepository(TrainerWorkloadMongoRepository mongo) {
        this.mongo = mongo;
    }

    @Override
    public Optional<TrainerWorkload> findByUsername(String username) {
        Optional<TrainerWorkload> workload = mongo.findById(username).map(TrainerWorkloadDocumentMapper::toDomain);
        log.debug("Read the workload of trainer username={}: {}", username, workload.isPresent() ? "found" : "not found");
        return workload;
    }

    /**
     * Reads the trainer's document, applies the change and saves the result, see the class comment for what
     * happens when another change comes in between. The change may therefore be called more than once for one
     * call of this method, so it must only compute the new value and have no other effect.
     *
     * @throws ConcurrentWorkloadUpdateException if every try found the document changed by someone else
     */
    @Override
    public TrainerWorkload compute(String username, Function<Optional<TrainerWorkload>, TrainerWorkload> change) {
        for (int attempt = 1; ; attempt++) {
            Optional<TrainerWorkloadDocument> stored = mongo.findById(username);
            Long version = stored.map(TrainerWorkloadDocument::getVersion).orElse(null);
            log.debug("Read the workload of trainer username={} for a change (try {}): {}", username, attempt,
                    stored.isPresent() ? "version " + version : "new trainer");

            TrainerWorkload changed = change.apply(stored.map(TrainerWorkloadDocumentMapper::toDomain));
            try {
                TrainerWorkloadDocument saved = mongo.save(TrainerWorkloadDocumentMapper.toDocument(changed, version));
                log.debug("Saved the workload of trainer username={}, now at version {}", username, saved.getVersion());
                return changed;
            } catch (OptimisticLockingFailureException | DuplicateKeyException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw new ConcurrentWorkloadUpdateException("The workload of trainer username=" + username
                            + " was changed by others " + MAX_ATTEMPTS + " times in a row", e);
                }
                log.warn("The workload of trainer username={} was changed meanwhile (try {} of {}), reading it again",
                        username, attempt, MAX_ATTEMPTS);
                pauseBeforeRetry(attempt);
            }
        }
    }

    /** A short random pause, a little longer after every try, so competing changes stop colliding all the time. */
    private static void pauseBeforeRetry(int attempt) {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(1, 5L * attempt + 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConcurrentWorkloadUpdateException("Interrupted while waiting to try the update again", e);
        }
    }
}

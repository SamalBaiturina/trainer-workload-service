package com.epam.gymcrm.workload.application.service;

import com.epam.gymcrm.workload.application.port.out.TrainerWorkloadRepository;
import com.epam.gymcrm.workload.domain.exception.NotFoundException;
import com.epam.gymcrm.workload.domain.exception.ValidationException;
import com.epam.gymcrm.workload.domain.model.ActionType;
import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.YearMonth;

/** Counts each trainer's training minutes per month from the trainings added and deleted in Gym CRM. */
@Service
public class WorkloadService {

    private static final Logger log = LoggerFactory.getLogger(WorkloadService.class);

    private final TrainerWorkloadRepository repository;

    public WorkloadService(TrainerWorkloadRepository repository) {
        this.repository = repository;
    }

    /**
     * Adds the training's minutes to its month (ADD) or takes them away (DELETE).
     * A trainer seen for the first time is created; the name and status are always refreshed
     * from the update, because Gym CRM owns them.
     *
     * @return the trainer's workload after the change
     * @throws ValidationException if a field is missing or the duration is not positive
     */
    public TrainerWorkload update(WorkloadUpdate update) {
        validate(update);
        YearMonth month = YearMonth.from(update.trainingDate());
        int minutes = update.actionType() == ActionType.ADD
                ? update.trainingDuration()
                : -update.trainingDuration();

        TrainerWorkload saved = repository.compute(update.username(), current -> {
            TrainerWorkload workload = current
                    .orElseGet(() -> TrainerWorkload.of(update.username(), update.firstName(),
                            update.lastName(), update.active()))
                    .withTrainer(update.firstName(), update.lastName(), update.active());
            if (minutes < 0 && workload.minutesIn(month) < -minutes) {
                log.warn("Trainer username={} has {} min in {}, fewer than the {} min to delete; the month is set to 0",
                        update.username(), workload.minutesIn(month), month, -minutes);
            }
            return workload.addMinutes(month, minutes);
        });

        log.info("{} {} min for trainer username={} in {}: the month has {} min",
                update.actionType(), update.trainingDuration(), update.username(), month, saved.minutesIn(month));
        return saved;
    }

    /**
     * The trainer's whole workload, by year and month.
     *
     * @throws NotFoundException if the trainer has no workload
     */
    public TrainerWorkload getWorkload(String username) {
        if (username == null || username.isBlank()) {
            throw new ValidationException("username is required");
        }
        return repository.findByUsername(username).orElseThrow(() -> {
            log.warn("Workload of trainer username={} not found", username);
            return new NotFoundException("Workload not found for trainer: " + username);
        });
    }

    /**
     * Total training minutes of the trainer in the month, 0 if the month has no trainings.
     *
     * @throws NotFoundException if the trainer has no workload
     */
    public int getMonthlyMinutes(String username, YearMonth month) {
        if (month == null) {
            throw new ValidationException("month is required");
        }
        return getWorkload(username).minutesIn(month);
    }

    private static void validate(WorkloadUpdate update) {
        if (update == null) {
            throw new ValidationException("workload update is required");
        }
        requireText(update.username(), "username");
        requireText(update.firstName(), "firstName");
        requireText(update.lastName(), "lastName");
        if (update.trainingDate() == null) {
            throw new ValidationException("trainingDate is required");
        }
        if (update.trainingDuration() <= 0) {
            throw new ValidationException("trainingDuration must be positive");
        }
        if (update.actionType() == null) {
            throw new ValidationException("actionType is required");
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new ValidationException(field + " is required");
        }
    }
}

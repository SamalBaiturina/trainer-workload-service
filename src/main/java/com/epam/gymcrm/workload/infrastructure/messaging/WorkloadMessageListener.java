package com.epam.gymcrm.workload.infrastructure.messaging;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import com.epam.gymcrm.workload.domain.exception.ValidationException;
import com.epam.gymcrm.workload.infrastructure.web.logging.TransactionIdFilter;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The consumer of the workload topic: takes every training that Gym CRM added or deleted and passes it to
 * {@link WorkloadService}. It replaces the former {@code POST /api/v1/workloads} call.
 * <p>
 * Spring calls {@link #onMessage} for every record; the JSON is already turned into a {@link WorkloadMessage}
 * (see {@link KafkaConfig}). What happens next depends on how the method ends:
 * <ul>
 *   <li>it returns: the workload is updated, Spring commits the record's offset, the group moves on;</li>
 *   <li>it throws {@link InvalidWorkloadMessageException} (a required field is missing, the action is unknown):
 *       a permanent error, the error handler sends the record to the dead-letter topic at once;</li>
 *   <li>it throws anything else (a temporary failure such as an unreachable database, a bug): the error is logged,
 *       the error handler tries the record again and sends it to the dead-letter topic if the last try fails too.</li>
 * </ul>
 * All instances of the service form one consumer group, each partition is read by one consumer of the group, in
 * order. The record's key is the trainer's username, so all records of one trainer are in one partition and are
 * processed one after another.
 * <p>
 * Logging has two levels. Transaction level: every record is one transaction of Gym CRM, its {@code transactionId}
 * header is put into the logging context, so the "received" and "processed" lines here (and every line below them,
 * from the service and the repository) carry the same id as the lines of Gym CRM. Operation level: what the
 * service changed (INFO) and each read and save in the database (DEBUG).
 */
@Component
public class WorkloadMessageListener {

    /** Record header with the transaction id of the operation in Gym CRM. */
    public static final String TRANSACTION_ID_HEADER = "transactionId";

    private static final Logger log = LoggerFactory.getLogger(WorkloadMessageListener.class);

    private final WorkloadService workloadService;
    private final Validator validator;

    public WorkloadMessageListener(WorkloadService workloadService, Validator validator) {
        this.workloadService = workloadService;
        this.validator = validator;
    }

    /**
     * Processes one record of the workload topic.
     *
     * @param message       the record's value, converted from JSON
     * @param transactionId the transaction id Gym CRM sent as a header; a new one if it is missing or not plain
     * @param partition     the partition the record came from, for the logs
     * @param offset        the record's offset in the partition, for the logs
     */
    @KafkaListener(topics = "${workload.messaging.topic}", concurrency = "${workload.messaging.concurrency}")
    public void onMessage(@Payload WorkloadMessage message,
                          @Header(name = TRANSACTION_ID_HEADER, required = false) byte[] transactionId,
                          @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
                          @Header(KafkaHeaders.OFFSET) long offset) {
        String id = TransactionIdFilter.validOrNew(
                transactionId == null ? null : new String(transactionId, StandardCharsets.UTF_8));
        MDC.put(TransactionIdFilter.MDC_KEY, id);
        try {
            log.info("Received {} from partition {} at offset {}", message, partition, offset);
            List<String> problems = problemsOf(message);
            if (!problems.isEmpty()) {
                throw new InvalidWorkloadMessageException(String.join("; ", problems));
            }
            update(message);
            log.info("Processed the workload event of trainer username={}", message.trainerUsername());
        } catch (InvalidWorkloadMessageException e) {
            log.warn("Invalid workload record for trainer username={} at partition {} offset {}: {}",
                    message.trainerUsername(), partition, offset, e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            log.error("Workload record for trainer username={} at partition {} offset {} failed",
                    message.trainerUsername(), partition, offset, e);
            throw e;
        } finally {
            MDC.remove(TransactionIdFilter.MDC_KEY);
        }
    }

    /** Passes a valid message to the service; a rule the service still finds broken is a permanent error too. */
    private void update(WorkloadMessage message) {
        try {
            workloadService.update(message.toUpdate());
        } catch (ValidationException e) {
            throw new InvalidWorkloadMessageException(e.getMessage());
        }
    }

    /** What is wrong with the message, one entry per field, sorted; empty for a valid message. */
    private List<String> problemsOf(WorkloadMessage message) {
        return validator.validate(message).stream()
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .sorted()
                .toList();
    }
}

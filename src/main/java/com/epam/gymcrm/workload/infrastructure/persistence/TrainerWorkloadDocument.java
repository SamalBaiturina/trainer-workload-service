package com.epam.gymcrm.workload.infrastructure.persistence;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.List;

/**
 * How a trainer's workload is stored in MongoDB: one document per trainer, the schema from the task.
 * <pre>
 * { _id: "ivan.petrov", firstName: "Ivan", lastName: "Petrov", status: true,
 *   years: [ { year: 2026, months: [ { month: 12, trainingSummaryDuration: 90 } ] } ],
 *   version: 3 }
 * </pre>
 * The username is the document's {@code _id}, so a search by username is a search by the primary key.
 * The compound index on first and last name speeds up a search by the trainer's name.
 * <p>
 * This class belongs to the persistence adapter only: the domain model ({@code TrainerWorkload}) knows nothing
 * about MongoDB, {@link TrainerWorkloadDocumentMapper} converts between the two.
 * <p>
 * {@code version} is Spring Data's optimistic lock: every save raises it by one, and a save of an old version
 * is rejected (see {@link MongoTrainerWorkloadRepository}).
 */
@Document(collection = TrainerWorkloadDocument.COLLECTION)
@CompoundIndex(name = TrainerWorkloadDocument.NAME_INDEX, def = "{'firstName': 1, 'lastName': 1}")
public class TrainerWorkloadDocument {

    /** The name of the MongoDB collection. */
    public static final String COLLECTION = "trainer_workloads";

    /** The name of the index on the trainer's first and last name. */
    public static final String NAME_INDEX = "first_name_last_name_idx";

    @Id
    private final String username;
    private final String firstName;
    private final String lastName;
    /** The trainer's status: true for an active trainer (a Boolean, as the task requires). */
    private final Boolean status;
    private final List<YearDocument> years;
    @Version
    private Long version;

    /** Used by Spring Data to read a document and by the mapper to build one; a null version means a new document. */
    public TrainerWorkloadDocument(String username, String firstName, String lastName, Boolean status,
                                   List<YearDocument> years, Long version) {
        this.username = username;
        this.firstName = firstName;
        this.lastName = lastName;
        this.status = status;
        this.years = years;
        this.version = version;
    }

    public String getUsername() {
        return username;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public Boolean getStatus() {
        return status;
    }

    public List<YearDocument> getYears() {
        return years;
    }

    public Long getVersion() {
        return version;
    }

    /**
     * One year of a trainer's trainings.
     *
     * @param year   the year, for example 2026
     * @param months the months of the year that have trainings
     */
    public record YearDocument(int year, List<MonthDocument> months) {
    }

    /**
     * One month of a trainer's trainings.
     *
     * @param month                   the month number, 1 to 12
     * @param trainingSummaryDuration total training minutes of the month (a number)
     */
    public record MonthDocument(int month, int trainingSummaryDuration) {
    }
}

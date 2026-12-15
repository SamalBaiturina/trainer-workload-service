package com.epam.gymcrm.workload.infrastructure.persistence;

import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.YearMonth;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The repository with a mocked Spring Data repository: no database is needed, so the test is fast. The real
 * database is checked by {@link MongoTrainerWorkloadRepositoryIntegrationTest}.
 */
@ExtendWith(MockitoExtension.class)
class MongoTrainerWorkloadRepositoryTest {

    private static final String USERNAME = "ivan.petrov";
    private static final YearMonth DECEMBER_2026 = YearMonth.of(2026, 12);
    private static final TrainerWorkload EMPTY = TrainerWorkload.of(USERNAME, "Ivan", "Petrov", true);

    @Mock
    private TrainerWorkloadMongoRepository mongo;
    @InjectMocks
    private MongoTrainerWorkloadRepository repository;

    /** The document as it is stored in the database: the trainer with the given minutes in December 2026. */
    private static TrainerWorkloadDocument stored(long version, int minutes) {
        return TrainerWorkloadDocumentMapper.toDocument(EMPTY.addMinutes(DECEMBER_2026, minutes), version);
    }

    @Test
    void findByUsernameReturnsTheStoredWorkload() {
        when(mongo.findById(USERNAME)).thenReturn(Optional.of(stored(0, 60)));

        TrainerWorkload found = repository.findByUsername(USERNAME).orElseThrow();

        assertThat(found.minutesIn(DECEMBER_2026)).isEqualTo(60);
    }

    @Test
    void findByUsernameOfAnUnknownTrainerIsEmpty() {
        when(mongo.findById(USERNAME)).thenReturn(Optional.empty());

        assertThat(repository.findByUsername(USERNAME)).isEmpty();
    }

    @Test
    void computeOfANewTrainerSavesADocumentWithoutVersion() {
        when(mongo.findById(USERNAME)).thenReturn(Optional.empty());
        when(mongo.save(any(TrainerWorkloadDocument.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TrainerWorkload result = repository.compute(USERNAME, current -> {
            assertThat(current).isEmpty();
            return EMPTY.addMinutes(DECEMBER_2026, 60);
        });

        ArgumentCaptor<TrainerWorkloadDocument> saved = ArgumentCaptor.forClass(TrainerWorkloadDocument.class);
        verify(mongo).save(saved.capture());
        assertThat(saved.getValue().getUsername()).isEqualTo(USERNAME);
        assertThat(saved.getValue().getVersion()).isNull();
        assertThat(result.minutesIn(DECEMBER_2026)).isEqualTo(60);
    }

    @Test
    void computeOfAKnownTrainerChangesTheStoredWorkloadAndKeepsItsVersion() {
        when(mongo.findById(USERNAME)).thenReturn(Optional.of(stored(4, 60)));
        when(mongo.save(any(TrainerWorkloadDocument.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TrainerWorkload result = repository.compute(USERNAME,
                current -> current.orElseThrow().addMinutes(DECEMBER_2026, 30));

        ArgumentCaptor<TrainerWorkloadDocument> saved = ArgumentCaptor.forClass(TrainerWorkloadDocument.class);
        verify(mongo).save(saved.capture());
        assertThat(saved.getValue().getVersion()).isEqualTo(4L);
        assertThat(result.minutesIn(DECEMBER_2026)).isEqualTo(90);
    }

    @Test
    void computeReadsTheDocumentAgainAfterAVersionConflict() {
        when(mongo.findById(USERNAME)).thenReturn(Optional.of(stored(0, 60)), Optional.of(stored(1, 100)));
        when(mongo.save(any(TrainerWorkloadDocument.class)))
                .thenThrow(new OptimisticLockingFailureException("version conflict"))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TrainerWorkload result = repository.compute(USERNAME,
                current -> current.orElseThrow().addMinutes(DECEMBER_2026, 10));

        // the second try works with the fresh document (100 minutes), not with the one read first (60)
        assertThat(result.minutesIn(DECEMBER_2026)).isEqualTo(110);
        verify(mongo, times(2)).save(any(TrainerWorkloadDocument.class));
    }

    @Test
    void computeTriesAgainWhenAnotherChangeCreatedTheTrainerFirst() {
        when(mongo.findById(USERNAME)).thenReturn(Optional.empty(), Optional.of(stored(0, 20)));
        when(mongo.save(any(TrainerWorkloadDocument.class)))
                .thenThrow(new DuplicateKeyException("the trainer already exists"))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TrainerWorkload result = repository.compute(USERNAME,
                current -> current.orElse(EMPTY).addMinutes(DECEMBER_2026, 10));

        assertThat(result.minutesIn(DECEMBER_2026)).isEqualTo(30);
        verify(mongo, times(2)).save(any(TrainerWorkloadDocument.class));
    }

    @Test
    void computeGivesUpAfterTooManyConflicts() {
        when(mongo.findById(USERNAME)).thenReturn(Optional.empty());
        when(mongo.save(any(TrainerWorkloadDocument.class)))
                .thenThrow(new OptimisticLockingFailureException("version conflict"));

        assertThatThrownBy(() -> repository.compute(USERNAME, current -> EMPTY))
                .isInstanceOf(ConcurrentWorkloadUpdateException.class)
                .hasMessageContaining(USERNAME)
                .hasCauseInstanceOf(OptimisticLockingFailureException.class);
        verify(mongo, times(MongoTrainerWorkloadRepository.MAX_ATTEMPTS)).save(any(TrainerWorkloadDocument.class));
    }

    @Test
    void computeStopsWhenItIsInterruptedWhileWaitingToTryAgain() {
        when(mongo.findById(USERNAME)).thenReturn(Optional.empty());
        when(mongo.save(any(TrainerWorkloadDocument.class)))
                .thenThrow(new OptimisticLockingFailureException("version conflict"));

        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> repository.compute(USERNAME, current -> EMPTY))
                    .isInstanceOf(ConcurrentWorkloadUpdateException.class)
                    .hasMessageContaining("Interrupted");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            // clear the flag, so that it does not leak into the next test
            Thread.interrupted();
        }
    }

    @Test
    void computeDoesNotHideOtherDatabaseErrors() {
        when(mongo.findById(USERNAME)).thenReturn(Optional.empty());
        when(mongo.save(any(TrainerWorkloadDocument.class)))
                .thenThrow(new DataAccessResourceFailureException("the database is not reachable"));

        assertThatThrownBy(() -> repository.compute(USERNAME, current -> EMPTY))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(mongo, times(1)).save(any(TrainerWorkloadDocument.class));
    }
}

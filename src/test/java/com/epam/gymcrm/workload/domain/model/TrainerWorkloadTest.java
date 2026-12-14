package com.epam.gymcrm.workload.domain.model;

import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TrainerWorkloadTest {

    private static final YearMonth DECEMBER_2026 = YearMonth.of(2026, 12);
    private static final YearMonth JANUARY_2027 = YearMonth.of(2027, 1);

    private final TrainerWorkload empty = TrainerWorkload.of("ivan.petrov", "Ivan", "Petrov", true);

    @Test
    void newTrainerHasNoYears() {
        assertThat(empty.years()).isEmpty();
        assertThat(empty.minutesIn(DECEMBER_2026)).isZero();
    }

    @Test
    void addMinutesSumsTheTrainingsOfOneMonth() {
        TrainerWorkload workload = empty.addMinutes(DECEMBER_2026, 60).addMinutes(DECEMBER_2026, 30);

        assertThat(workload.minutesIn(DECEMBER_2026)).isEqualTo(90);
    }

    @Test
    void addMinutesGroupsMonthsByYearInCalendarOrder() {
        TrainerWorkload workload = empty
                .addMinutes(JANUARY_2027, 45)
                .addMinutes(YearMonth.of(2026, 11), 20)
                .addMinutes(DECEMBER_2026, 60);

        assertThat(workload.years()).containsExactly(
                new YearSummary(2026, List.of(new MonthSummary(11, 20), new MonthSummary(12, 60))),
                new YearSummary(2027, List.of(new MonthSummary(1, 45))));
    }

    @Test
    void negativeMinutesTakeTimeAway() {
        TrainerWorkload workload = empty.addMinutes(DECEMBER_2026, 90).addMinutes(DECEMBER_2026, -60);

        assertThat(workload.minutesIn(DECEMBER_2026)).isEqualTo(30);
    }

    @Test
    void minutesNeverGoBelowZeroAndAnEmptyMonthAndYearAreRemoved() {
        TrainerWorkload workload = empty
                .addMinutes(DECEMBER_2026, 30)
                .addMinutes(JANUARY_2027, 45)
                .addMinutes(JANUARY_2027, -100);

        assertThat(workload.minutesIn(JANUARY_2027)).isZero();
        assertThat(workload.years()).containsExactly(
                new YearSummary(2026, List.of(new MonthSummary(12, 30))));
    }

    @Test
    void withTrainerChangesNameAndStatusAndKeepsTheMinutes() {
        TrainerWorkload workload = empty.addMinutes(DECEMBER_2026, 60).withTrainer("Ivan", "Sidorov", false);

        assertThat(workload.lastName()).isEqualTo("Sidorov");
        assertThat(workload.active()).isFalse();
        assertThat(workload.minutesIn(DECEMBER_2026)).isEqualTo(60);
    }

    @Test
    void changesReturnANewObjectAndLeaveTheOriginalAsItWas() {
        empty.addMinutes(DECEMBER_2026, 60);

        assertThat(empty.minutesIn(DECEMBER_2026)).isZero();
    }

    @Test
    void yearsCannotBeChangedFromOutside() {
        List<YearSummary> years = new ArrayList<>();
        TrainerWorkload workload = new TrainerWorkload("ivan.petrov", "Ivan", "Petrov", true, years);
        years.add(new YearSummary(2026, List.of(new MonthSummary(12, 60))));

        assertThat(workload.years()).isEmpty();
        assertThatThrownBy(() -> workload.years().add(new YearSummary(2027, List.of())))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}

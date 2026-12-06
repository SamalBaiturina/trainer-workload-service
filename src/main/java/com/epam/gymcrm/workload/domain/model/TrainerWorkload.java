package com.epam.gymcrm.workload.domain.model;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Training minutes of one trainer, grouped by year and month (the model from the task).
 * The record is immutable: every change returns a new object.
 *
 * @param username  the trainer's username, the key of the workload
 * @param firstName the trainer's first name
 * @param lastName  the trainer's last name
 * @param active    whether the trainer's account is active
 * @param years     the years that have trainings, in calendar order
 */
public record TrainerWorkload(String username, String firstName, String lastName, boolean active,
                              List<YearSummary> years) {

    public TrainerWorkload {
        years = List.copyOf(years);
    }

    /** A trainer with no trainings yet. */
    public static TrainerWorkload of(String username, String firstName, String lastName, boolean active) {
        return new TrainerWorkload(username, firstName, lastName, active, List.of());
    }

    /** The same minutes with the trainer's current name and status. */
    public TrainerWorkload withTrainer(String firstName, String lastName, boolean active) {
        return new TrainerWorkload(username, firstName, lastName, active, years);
    }

    /** Total minutes of the month, 0 if the month has no trainings. */
    public int minutesIn(YearMonth month) {
        return toMonths().getOrDefault(month, 0);
    }

    /**
     * Adds minutes to the month; a negative value takes them away. The total never goes below
     * zero, and a month (and then a year) left with zero minutes is removed.
     */
    public TrainerWorkload addMinutes(YearMonth month, int minutes) {
        SortedMap<YearMonth, Integer> months = toMonths();
        int total = Math.max(0, months.getOrDefault(month, 0) + minutes);
        if (total == 0) {
            months.remove(month);
        } else {
            months.put(month, total);
        }
        return new TrainerWorkload(username, firstName, lastName, active, fromMonths(months));
    }

    /** Flattens years and months into one sorted map, which is easier to change. */
    private SortedMap<YearMonth, Integer> toMonths() {
        SortedMap<YearMonth, Integer> months = new TreeMap<>();
        for (YearSummary year : years) {
            for (MonthSummary month : year.months()) {
                months.put(YearMonth.of(year.year(), month.month()), month.trainingSummaryDuration());
            }
        }
        return months;
    }

    /** Groups the sorted months back into years. */
    private static List<YearSummary> fromMonths(SortedMap<YearMonth, Integer> months) {
        Map<Integer, List<MonthSummary>> byYear = new TreeMap<>();
        months.forEach((yearMonth, minutes) -> byYear
                .computeIfAbsent(yearMonth.getYear(), year -> new ArrayList<>())
                .add(new MonthSummary(yearMonth.getMonthValue(), minutes)));
        return byYear.entrySet().stream()
                .map(entry -> new YearSummary(entry.getKey(), entry.getValue()))
                .toList();
    }
}

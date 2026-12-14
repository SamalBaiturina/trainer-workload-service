package com.epam.gymcrm.workload.domain.model;

import java.util.List;

/**
 * Training minutes of one year, month by month.
 *
 * @param year   the year, for example 2026
 * @param months the months that have trainings, in calendar order
 */
public record YearSummary(int year, List<MonthSummary> months) {

    public YearSummary {
        months = List.copyOf(months);
    }
}

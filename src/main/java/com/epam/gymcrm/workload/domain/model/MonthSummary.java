package com.epam.gymcrm.workload.domain.model;

/**
 * Training minutes of one month.
 *
 * @param month                   month number, 1 (January) to 12 (December)
 * @param trainingSummaryDuration total minutes of the trainer's trainings in this month
 */
public record MonthSummary(int month, int trainingSummaryDuration) {
}

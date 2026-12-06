package com.epam.gymcrm.workload.application.service;

import com.epam.gymcrm.workload.domain.model.ActionType;

import java.time.LocalDate;

/**
 * A training that was added or deleted in Gym CRM, with the trainer it belongs to.
 *
 * @param username         the trainer's username
 * @param firstName        the trainer's first name
 * @param lastName         the trainer's last name
 * @param active           whether the trainer's account is active
 * @param trainingDate     the day of the training; it decides the year and month
 * @param trainingDuration the training's length in minutes, positive
 * @param actionType       ADD to count the minutes, DELETE to take them away
 */
public record WorkloadUpdate(String username, String firstName, String lastName, boolean active,
                             LocalDate trainingDate, int trainingDuration, ActionType actionType) {
}

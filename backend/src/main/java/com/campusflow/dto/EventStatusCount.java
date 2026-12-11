package com.campusflow.dto;

import com.campusflow.domain.RegistrationStatus;

public record EventStatusCount(
        Long eventId,
        RegistrationStatus status,
        Long cnt
) {
}

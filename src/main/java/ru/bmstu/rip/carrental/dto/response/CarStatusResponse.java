package ru.bmstu.rip.carrental.dto.response;

import ru.bmstu.rip.carrental.entity.CarStatus;

import java.time.Instant;

public record CarStatusResponse(
        long carId,
        CarStatus.State status,
        Instant changedAt,
        boolean available
) {
}

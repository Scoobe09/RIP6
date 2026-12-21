package ru.bmstu.rip.carrental.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

public record Rental(
        long id,
        long customerId,
        long carId,
        LocalDate startDate,
        LocalDate endDate,
        Status status,
        BigDecimal totalCost
) {
    public enum Status {
        BOOKED, CANCELLED, RETURNED
    }

    public Rental withStatus(Status newStatus) {
        return new Rental(id, customerId, carId, startDate, endDate, newStatus, totalCost);
    }
}

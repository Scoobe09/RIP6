package ru.bmstu.rip.carrental.entity;

import java.time.LocalDate;

public record DateRange(LocalDate startDate, LocalDate endDate) {
    public DateRange {
        validate(startDate, endDate);
    }

    public static void validate(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || !startDate.isBefore(endDate)) {
            throw new IllegalArgumentException("Укажите обе даты. Дата окончания должна быть позже даты начала");
        }
    }
}

package ru.bmstu.rip.carrental.entity;

import java.time.LocalDate;

public record DateRange(LocalDate startDate, LocalDate endDate) {
    public DateRange {
        if (startDate == null || endDate == null || !startDate.isBefore(endDate)) {
            throw new IllegalArgumentException("Укажите обе даты. Дата окончания должна быть позже даты начала");
        }
    }

    // В день возврата машину уже можно выдать следующему клиенту.
    public boolean overlaps(DateRange other) {
        return startDate.isBefore(other.endDate) && other.startDate.isBefore(endDate);
    }
}

package ru.bmstu.rip.carrental.event;

import ru.bmstu.rip.carrental.entity.DateRange;

import java.time.LocalDate;
import java.util.UUID;

public record RentalEvent(
        UUID eventId,
        Type type,
        long rentalId,
        long carId,
        LocalDate startDate,
        LocalDate endDate
) {
    public enum Type {
        CarRented, CarReturned, RentalCancelled
    }

    public RentalEvent {
        if (eventId == null || type == null || rentalId <= 0 || carId <= 0) {
            throw new IllegalArgumentException("Для события нужны тип и идентификаторы события, аренды и машины");
        }
        DateRange.validate(startDate, endDate);
    }
}

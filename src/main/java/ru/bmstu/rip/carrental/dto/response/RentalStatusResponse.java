package ru.bmstu.rip.carrental.dto.response;

import ru.bmstu.rip.carrental.entity.Rental;

import java.time.LocalDate;

public record RentalStatusResponse(long rentalId, Rental.Status status, boolean canCancel, boolean canReturn) {
    public static RentalStatusResponse from(Rental rental, LocalDate today) {
        return new RentalStatusResponse(rental.getId(), rental.getStatus(),
                rental.canCancel(today), rental.canReturn(today));
    }
}

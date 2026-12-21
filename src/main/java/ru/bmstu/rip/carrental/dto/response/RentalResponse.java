package ru.bmstu.rip.carrental.dto.response;

import ru.bmstu.rip.carrental.entity.Rental;

import java.math.BigDecimal;
import java.time.LocalDate;

public record RentalResponse(
        long id,
        long customerId,
        long carId,
        LocalDate startDate,
        LocalDate endDate,
        Rental.Status status,
        BigDecimal totalCost
) {
    public static RentalResponse from(Rental rental) {
        return new RentalResponse(rental.getId(), rental.getCustomer().getId(), rental.getCar().getId(),
                rental.getStartDate(), rental.getEndDate(), rental.getStatus(), rental.getTotalCost());
    }
}

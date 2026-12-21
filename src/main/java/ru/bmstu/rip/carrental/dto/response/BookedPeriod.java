package ru.bmstu.rip.carrental.dto.response;

import java.time.LocalDate;

public record BookedPeriod(long rentalId, LocalDate startDate, LocalDate endDate) {
}

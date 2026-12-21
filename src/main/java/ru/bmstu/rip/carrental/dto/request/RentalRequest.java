package ru.bmstu.rip.carrental.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;

public record RentalRequest(
        @NotNull(message = "Укажите клиента")
        @Positive(message = "Идентификатор клиента должен быть положительным")
        Long customerId,

        @NotNull(message = "Укажите автомобиль")
        @Positive(message = "Идентификатор автомобиля должен быть положительным")
        Long carId,

        @NotNull(message = "Укажите дату начала аренды")
        LocalDate startDate,

        @NotNull(message = "Укажите дату окончания аренды")
        LocalDate endDate
) {
}

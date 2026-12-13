package ru.bmstu.rip.carrental.dto.request;

import jakarta.validation.constraints.NotNull;
import ru.bmstu.rip.carrental.entity.CarStatus;

public record StatusRequest(
        @NotNull(message = "Укажите статус AVAILABLE или MAINTENANCE") CarStatus.State status
) {
}

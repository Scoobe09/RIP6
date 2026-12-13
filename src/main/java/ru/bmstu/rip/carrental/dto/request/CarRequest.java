package ru.bmstu.rip.carrental.dto.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.Locale;

public record CarRequest(
        @NotBlank(message = "Укажите марку")
        @Size(max = 60, message = "В марке должно быть не больше 60 символов")
        String brand,

        @NotBlank(message = "Укажите модель")
        @Size(max = 80, message = "В модели должно быть не больше 80 символов")
        String model,

        @NotNull(message = "Укажите год выпуска")
        @Min(value = 1886, message = "Год выпуска должен быть не раньше 1886")
        Integer year,

        @NotBlank(message = "Укажите регистрационный номер")
        @Pattern(regexp = "[А-ЯЁA-Z0-9]{2,15}", message = "Номер должен содержать от 2 до 15 букв и цифр")
        String registrationNumber,

        @NotBlank(message = "Укажите класс автомобиля")
        @Size(max = 40, message = "В названии класса должно быть не больше 40 символов")
        String carClass,

        @NotNull(message = "Укажите стоимость аренды за сутки")
        @Positive(message = "Стоимость должна быть больше нуля")
        @Digits(integer = 8, fraction = 2, message = "Допускается до 8 цифр в рублях и до 2 в копейках")
        BigDecimal dailyRate
) {
    public CarRequest {
        if (registrationNumber != null) {
            registrationNumber = registrationNumber.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        }
    }
}

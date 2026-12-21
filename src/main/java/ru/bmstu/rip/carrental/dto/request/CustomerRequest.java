package ru.bmstu.rip.carrental.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Locale;

public record CustomerRequest(
        @NotBlank(message = "Укажите имя клиента")
        @Size(max = 100, message = "В имени должно быть не больше 100 символов")
        String name,

        @NotBlank(message = "Укажите email")
        @Email(message = "Укажите корректный email")
        @Size(max = 254, message = "Слишком длинный email")
        String email,

        @NotBlank(message = "Укажите номер водительского удостоверения")
        @Pattern(regexp = "[А-ЯЁA-Z0-9]{4,20}", message = "Номер должен содержать от 4 до 20 букв и цифр")
        String driverLicenseNumber
) {
    public CustomerRequest {
        if (email != null) {
            email = email.strip().toLowerCase(Locale.ROOT);
        }
        if (driverLicenseNumber != null) {
            driverLicenseNumber = driverLicenseNumber.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        }
    }
}

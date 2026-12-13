package ru.bmstu.rip.carrental.entity;

import java.math.BigDecimal;

public record Car(
        long id,
        String brand,
        String model,
        int year,
        String registrationNumber,
        String carClass,
        BigDecimal dailyRate
) {
}

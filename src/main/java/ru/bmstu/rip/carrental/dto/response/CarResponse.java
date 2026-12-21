package ru.bmstu.rip.carrental.dto.response;

import ru.bmstu.rip.carrental.entity.Car;

import java.math.BigDecimal;

public record CarResponse(
        long id,
        String brand,
        String model,
        int year,
        String registrationNumber,
        String carClass,
        BigDecimal dailyRate
) {
    public static CarResponse from(Car car) {
        return new CarResponse(car.getId(), car.getBrand(), car.getModel(), car.getYear(),
                car.getRegistrationNumber(), car.getCarClass(), car.getDailyRate());
    }
}

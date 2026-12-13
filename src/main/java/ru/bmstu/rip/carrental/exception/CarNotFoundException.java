package ru.bmstu.rip.carrental.exception;

public class CarNotFoundException extends RuntimeException {
    public CarNotFoundException(long id) {
        super("Автомобиль с id " + id + " не найден");
    }
}

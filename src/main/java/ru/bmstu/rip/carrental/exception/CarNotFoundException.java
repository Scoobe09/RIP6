package ru.bmstu.rip.carrental.exception;

public class CarNotFoundException extends ResourceNotFoundException {
    public CarNotFoundException(long id) {
        super("Автомобиль с id " + id + " не найден");
    }
}

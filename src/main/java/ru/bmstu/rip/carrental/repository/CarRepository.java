package ru.bmstu.rip.carrental.repository;

import ru.bmstu.rip.carrental.entity.Car;
import ru.bmstu.rip.carrental.entity.CarStatus;
import ru.bmstu.rip.carrental.entity.DateRange;

import java.util.List;
import java.util.Optional;

public interface CarRepository {
    long nextId();
    void save(Car car);
    List<Car> findAll();
    Optional<Car> findById(long id);
    void deleteById(long id);

    void saveStatus(CarStatus status);
    CarStatus findStatus(long carId);

    void addPeriod(long carId, DateRange period);
    void removePeriod(long carId, DateRange period);
    List<DateRange> findPeriods(long carId);
}

package ru.bmstu.rip.carrental.repository;

import org.springframework.stereotype.Repository;
import ru.bmstu.rip.carrental.entity.Car;
import ru.bmstu.rip.carrental.entity.CarStatus;
import ru.bmstu.rip.carrental.entity.DateRange;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class InMemoryCarRepository implements CarRepository {
    private final Map<Long, Car> cars = new LinkedHashMap<>();
    private final Map<Long, CarStatus> statuses = new HashMap<>();
    private final Map<Long, List<DateRange>> periods = new HashMap<>();
    private long lastId;

    @Override
    public long nextId() {
        return ++lastId;
    }

    @Override
    public void save(Car car) {
        cars.put(car.id(), car);
    }

    @Override
    public List<Car> findAll() {
        return List.copyOf(cars.values());
    }

    @Override
    public Optional<Car> findById(long id) {
        return Optional.ofNullable(cars.get(id));
    }

    @Override
    public void deleteById(long id) {
        cars.remove(id);
        statuses.remove(id);
        periods.remove(id);
    }

    @Override
    public void saveStatus(CarStatus status) {
        statuses.put(status.carId(), status);
    }

    @Override
    public CarStatus findStatus(long carId) {
        return statuses.get(carId);
    }

    @Override
    public void addPeriod(long carId, DateRange period) {
        periods.computeIfAbsent(carId, id -> new ArrayList<>()).add(period);
    }

    @Override
    public void removePeriod(long carId, DateRange period) {
        List<DateRange> calendar = periods.get(carId);
        if (calendar != null) {
            calendar.remove(period);
        }
    }

    @Override
    public List<DateRange> findPeriods(long carId) {
        return List.copyOf(periods.getOrDefault(carId, List.of()));
    }
}

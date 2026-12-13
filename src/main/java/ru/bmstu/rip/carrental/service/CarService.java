package ru.bmstu.rip.carrental.service;

import org.springframework.stereotype.Service;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.response.CarResponse;
import ru.bmstu.rip.carrental.dto.response.CarStatusResponse;
import ru.bmstu.rip.carrental.entity.Car;
import ru.bmstu.rip.carrental.entity.CarStatus;
import ru.bmstu.rip.carrental.entity.DateRange;
import ru.bmstu.rip.carrental.exception.CarNotFoundException;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.repository.CarRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;

import static ru.bmstu.rip.carrental.entity.CarStatus.State.AVAILABLE;
import static ru.bmstu.rip.carrental.entity.CarStatus.State.MAINTENANCE;

@Service
public class CarService {
    private final CarRepository repository;
    private final Clock clock;

    public CarService(CarRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public synchronized CarResponse create(CarRequest request) {
        checkCar(request, null);
        long id = repository.nextId();
        Car car = toCar(id, request);
        repository.save(car);
        repository.saveStatus(new CarStatus(id, AVAILABLE, clock.instant()));
        return CarResponse.from(car);
    }

    public synchronized CarResponse update(long id, CarRequest request) {
        requireCar(id);
        checkCar(request, id);
        Car car = toCar(id, request);
        repository.save(car);
        return CarResponse.from(car);
    }

    public synchronized CarResponse get(long id) {
        return CarResponse.from(requireCar(id));
    }

    public synchronized List<CarResponse> findAll(String brand, String carClass, LocalDate startDate, LocalDate endDate) {
        DateRange dates = startDate == null && endDate == null ? null : new DateRange(startDate, endDate);
        return repository.findAll().stream()
                .filter(car -> brand == null || car.brand().equalsIgnoreCase(brand.strip()))
                .filter(car -> carClass == null || car.carClass().equalsIgnoreCase(carClass.strip()))
                .filter(car -> dates == null || isAvailable(car.id(), dates))
                .map(CarResponse::from)
                .toList();
    }

    public synchronized void delete(long id) {
        requireCar(id);
        checkNoReservations(id);
        repository.deleteById(id);
    }

    public synchronized CarStatusResponse getStatus(long id, LocalDate startDate, LocalDate endDate) {
        requireCar(id);
        if (startDate == null && endDate == null) {
            startDate = LocalDate.now(clock);
            endDate = startDate.plusDays(1);
        }
        CarStatus status = repository.findStatus(id);
        boolean available = isAvailable(id, new DateRange(startDate, endDate));
        return new CarStatusResponse(id, status.status(), status.changedAt(), available);
    }

    public synchronized CarStatusResponse changeStatus(long id, CarStatus.State status) {
        requireCar(id);
        if (status == MAINTENANCE) {
            checkNoReservations(id);
        }
        if (repository.findStatus(id).status() != status) {
            repository.saveStatus(new CarStatus(id, status, clock.instant()));
        }
        return getStatus(id, null, null);
    }

    // Модуль аренды получает тариф только после того, как занял даты.
    public synchronized BigDecimal reserve(long carId, LocalDate startDate, LocalDate endDate) {
        Car car = requireCar(carId);
        DateRange dates = new DateRange(startDate, endDate);
        if (startDate.isBefore(LocalDate.now(clock))) {
            throw new IllegalArgumentException("Нельзя начать аренду в прошлом");
        }
        if (!isAvailable(carId, dates)) {
            throw new ConflictException("Автомобиль недоступен на выбранные даты");
        }
        repository.addPeriod(carId, dates);
        return car.dailyRate();
    }

    public synchronized void release(long carId, LocalDate startDate, LocalDate endDate) {
        requireCar(carId);
        repository.removePeriod(carId, new DateRange(startDate, endDate));
    }

    private boolean isAvailable(long carId, DateRange dates) {
        return repository.findStatus(carId).status() == AVAILABLE
                && repository.findPeriods(carId).stream().noneMatch(dates::overlaps);
    }

    private void checkNoReservations(long carId) {
        LocalDate today = LocalDate.now(clock);
        if (repository.findPeriods(carId).stream().anyMatch(period -> period.endDate().isAfter(today))) {
            throw new ConflictException("У автомобиля есть текущая или будущая бронь");
        }
    }

    private Car requireCar(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Идентификатор должен быть положительным числом");
        }
        return repository.findById(id).orElseThrow(() -> new CarNotFoundException(id));
    }

    private void checkCar(CarRequest request, Long currentId) {
        if (request.year() > Year.now(clock).getValue()) {
            throw new IllegalArgumentException("Год выпуска не может быть больше текущего");
        }
        boolean duplicate = repository.findAll().stream()
                .anyMatch(car -> (currentId == null || car.id() != currentId)
                        && car.registrationNumber().equals(request.registrationNumber()));
        if (duplicate) {
            throw new ConflictException("Автомобиль с таким регистрационным номером уже есть");
        }
    }

    private Car toCar(long id, CarRequest request) {
        return new Car(id, request.brand().strip(), request.model().strip(), request.year(),
                request.registrationNumber(), request.carClass().strip(), request.dailyRate());
    }
}

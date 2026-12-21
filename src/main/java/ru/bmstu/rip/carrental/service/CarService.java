package ru.bmstu.rip.carrental.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.bmstu.rip.carrental.cache.RedisCache;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.response.BookedPeriod;
import ru.bmstu.rip.carrental.dto.response.CarResponse;
import ru.bmstu.rip.carrental.dto.response.CarStatusResponse;
import ru.bmstu.rip.carrental.entity.Car;
import ru.bmstu.rip.carrental.entity.CarStatus;
import ru.bmstu.rip.carrental.entity.DateRange;
import ru.bmstu.rip.carrental.exception.CarNotFoundException;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.repository.CarCalendarRepository;
import ru.bmstu.rip.carrental.repository.CarRepository;
import ru.bmstu.rip.carrental.repository.CarStatusRepository;
import ru.bmstu.rip.carrental.repository.RentalRepository;
import tools.jackson.core.type.TypeReference;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Locale;

import static ru.bmstu.rip.carrental.entity.CarStatus.State.AVAILABLE;
import static ru.bmstu.rip.carrental.entity.CarStatus.State.MAINTENANCE;

@Service
@Transactional(readOnly = true)
public class CarService {
    private static final String CATALOG = "rip6:cars";
    private final CarRepository cars;
    private final CarStatusRepository statuses;
    private final RentalRepository rentals;
    private final CarCalendarRepository calendar;
    private final Clock clock;
    private final RedisCache cache;
    @Value("${cache.car-ttl}")
    private Duration carTtl;
    @Value("${cache.catalog-ttl}")
    private Duration catalogTtl;

    public CarService(CarRepository cars, CarStatusRepository statuses, RentalRepository rentals,
                      CarCalendarRepository calendar, Clock clock, RedisCache cache) {
        this.cars = cars;
        this.statuses = statuses;
        this.rentals = rentals;
        this.calendar = calendar;
        this.clock = clock;
        this.cache = cache;
    }

    @Transactional
    public CarResponse create(CarRequest request) {
        checkCar(request, null);
        Car car = cars.save(new Car(request.brand().strip(), request.model().strip(), request.year(),
                request.registrationNumber(), request.carClass().strip(), request.dailyRate()));
        statuses.save(new CarStatus(car, clock.instant()));
        cache.evictAfterCommit(carKey(car.getId()), CATALOG);
        return CarResponse.from(car);
    }

    @Transactional
    public CarResponse update(long id, CarRequest request) {
        Car car = lockCar(id);
        checkCar(request, id);
        car.update(request.brand().strip(), request.model().strip(), request.year(),
                request.registrationNumber(), request.carClass().strip(), request.dailyRate());
        cache.evictAfterCommit(carKey(id), CATALOG);
        return CarResponse.from(car);
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public CarResponse get(long id) {
        checkId(id);
        return cache.get(carKey(id), carTtl, new TypeReference<>() {}, () -> CarResponse.from(requireCar(id)));
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<CarResponse> findAll(String brand, String carClass, LocalDate startDate, LocalDate endDate) {
        if (startDate != null || endDate != null) {
            DateRange.validate(startDate, endDate);
        }
        if (brand == null && carClass == null && startDate == null) {
            return cache.get(CATALOG, catalogTtl, new TypeReference<>() {}, () -> search(null, null, null, null));
        }
        return search(brand, carClass, startDate, endDate);
    }

    private List<CarResponse> search(String brand, String carClass, LocalDate startDate, LocalDate endDate) {
        return cars.search(normalize(brand), normalize(carClass), startDate, endDate).stream()
                .map(CarResponse::from)
                .toList();
    }

    @Transactional
    public void delete(long id) {
        Car car = lockCar(id);
        checkNoReservations(id);
        car.archive();
        cache.evictAfterCommit(carKey(id), CATALOG);
    }

    public List<BookedPeriod> getCalendar(long id) {
        requireCar(id);
        return calendar.findActive(id, LocalDate.now(clock));
    }

    public CarStatusResponse getStatus(long id, LocalDate startDate, LocalDate endDate) {
        requireCar(id);
        DateRange dates = startDate == null && endDate == null ? today() : new DateRange(startDate, endDate);
        return statusFor(id, dates);
    }

    @Transactional
    public CarStatusResponse changeStatus(long id, CarStatus.State status) {
        lockCar(id);
        if (status == MAINTENANCE) {
            checkNoReservations(id);
        }
        requireStatus(id).changeTo(status, clock.instant());
        return statusFor(id, today());
    }

    // Блокировку держит транзакция, которая записывает аренду.
    @Transactional(propagation = Propagation.MANDATORY)
    public Car lockAvailableCar(long id, LocalDate startDate, LocalDate endDate) {
        Car car = lockCar(id);
        DateRange dates = new DateRange(startDate, endDate);
        if (startDate.isBefore(LocalDate.now(clock))) {
            throw new IllegalArgumentException("Нельзя начать аренду в прошлом");
        }
        if (!statusFor(id, dates).available()) {
            throw new ConflictException("Автомобиль недоступен на выбранные даты");
        }
        return car;
    }

    private CarStatusResponse statusFor(long id, DateRange dates) {
        CarStatus status = requireStatus(id);
        boolean available = status.getStatus() == AVAILABLE
                && !rentals.hasOverlappingBooking(id, dates.startDate(), dates.endDate());
        return new CarStatusResponse(id, status.getStatus(), status.getChangedAt(), available);
    }

    private void checkNoReservations(long carId) {
        if (rentals.hasBookingAfter(carId, LocalDate.now(clock))) {
            throw new ConflictException("У автомобиля есть текущая или будущая бронь");
        }
    }

    private String carKey(long id) {
        return "rip6:car:" + id;
    }

    private Car requireCar(long id) {
        checkId(id);
        return cars.findByIdAndArchivedFalse(id).orElseThrow(() -> new CarNotFoundException(id));
    }

    private Car lockCar(long id) {
        checkId(id);
        return cars.findForUpdate(id).orElseThrow(() -> new CarNotFoundException(id));
    }

    private CarStatus requireStatus(long id) {
        return statuses.findById(id).orElseThrow(() -> new CarNotFoundException(id));
    }

    private void checkId(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Идентификатор должен быть положительным числом");
        }
    }

    private void checkCar(CarRequest request, Long currentId) {
        if (request.year() > Year.now(clock).getValue()) {
            throw new IllegalArgumentException("Год выпуска не может быть больше текущего");
        }
        if (cars.findByRegistrationNumberAndArchivedFalse(request.registrationNumber())
                .filter(car -> !car.getId().equals(currentId)).isPresent()) {
            throw new ConflictException("Автомобиль с таким регистрационным номером уже есть");
        }
    }

    private DateRange today() {
        LocalDate today = LocalDate.now(clock);
        return new DateRange(today, today.plusDays(1));
    }

    private String normalize(String value) {
        return value == null ? null : value.strip().toLowerCase(Locale.ROOT);
    }
}

package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.entity.CarStatus;
import ru.bmstu.rip.carrental.entity.Rental;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.exception.ResourceNotFoundException;
import ru.bmstu.rip.carrental.repository.InMemoryCarRepository;
import ru.bmstu.rip.carrental.repository.InMemoryRentalRepository;
import ru.bmstu.rip.carrental.service.CarService;
import ru.bmstu.rip.carrental.service.RentalService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RentalServiceTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-03-01T10:00:00Z"), ZoneOffset.UTC);
    private final LocalDate today = LocalDate.now(clock);
    private final LocalDate end = today.plusDays(4);
    private final InMemoryCarRepository carRepository = new InMemoryCarRepository();
    private final InMemoryRentalRepository repository = new InMemoryRentalRepository();
    private final CarService cars = new CarService(carRepository, clock);
    private final RentalService rentals = new RentalService(repository, cars, clock);
    private long carId;
    private long customerId;

    @BeforeEach
    void prepare() {
        carId = cars.create(car("2500.50")).id();
        customerId = rentals.createCustomer(new CustomerRequest("Анна", "anna@example.com", "7701123456")).id();
    }

    private CarRequest car(String price) {
        return new CarRequest("Skoda", "Octavia", 2022, "Т456МЕ77", "Comfort", new BigDecimal(price));
    }

    @Test
    void totalCostUsesOriginalRateAndExcludesReturnDay() {
        var rental = rentals.create(new RentalRequest(customerId, carId, today, end));
        cars.update(carId, car("3000.00"));
        assertEquals(new BigDecimal("10002.00"), rentals.get(rental.id()).totalCost());
        var next = rentals.create(new RentalRequest(customerId, carId, end, end.plusDays(1)));
        assertEquals(new BigDecimal("3000.00"), next.totalCost());
    }

    @Test
    void failedBookingDoesNotOccupyDatesOrAddHistory() {
        assertThrows(ResourceNotFoundException.class, () ->
                rentals.create(new RentalRequest(999L, carId, today, end)));
        assertTrue(cars.getStatus(carId, today, end).available());
        cars.changeStatus(carId, CarStatus.State.MAINTENANCE);
        assertThrows(ConflictException.class, () -> rentals.create(new RentalRequest(customerId, carId, today, end)));
        assertTrue(rentals.findByCustomer(customerId).isEmpty());
    }

    @Test
    void repeatingCancellationCannotReleaseAnotherCustomersBooking() {
        long otherId = rentals.createCustomer(new CustomerRequest("Марк", "mark@example.com", "7701123457")).id();
        var first = rentals.create(new RentalRequest(customerId, carId, today, end));
        rentals.cancel(first.id());
        var second = rentals.create(new RentalRequest(otherId, carId, today, end));

        assertThrows(ConflictException.class, () -> rentals.cancel(first.id()));
        assertThrows(ConflictException.class, () -> rentals.returnCar(first.id()));
        assertFalse(cars.getStatus(carId, today, end).available());
        assertEquals(1, rentals.findByCustomer(customerId).size());
        assertEquals(second, rentals.findByCustomer(otherId).getFirst());
    }

    @Test
    void futureBookingCanOnlyBeCancelled() {
        var rental = rentals.create(new RentalRequest(customerId, carId, today.plusDays(1), end));
        assertThrows(ConflictException.class, () -> rentals.returnCar(rental.id()));
        assertEquals(Rental.Status.CANCELLED, rentals.cancel(rental.id()).status());
        assertTrue(cars.getStatus(carId, today, end).available());
    }

    @Test
    void afterFirstDayOnlyReturnIsAllowed() {
        var rental = rentals.create(new RentalRequest(customerId, carId, today, end));
        Clock tomorrow = Clock.offset(clock, Duration.ofDays(1));
        var nextDay = new RentalService(repository, new CarService(carRepository, tomorrow), tomorrow);

        assertThrows(ConflictException.class, () -> nextDay.cancel(rental.id()));
        assertEquals(Rental.Status.RETURNED, nextDay.returnCar(rental.id()).status());
        assertTrue(cars.getStatus(carId, today.plusDays(1), end).available());
        assertThrows(ConflictException.class, () -> nextDay.returnCar(rental.id()));
    }

    @Test
    void failedSaveReleasesCar() {
        var brokenRepository = new InMemoryRentalRepository() {
            @Override
            public void saveRental(Rental rental) {
                throw new IllegalStateException("Ошибка записи");
            }
        };
        var service = new RentalService(brokenRepository, cars, clock);
        var customer = service.createCustomer(new CustomerRequest("Олег", "oleg@example.com", "12340000"));
        assertThrows(IllegalStateException.class, () ->
                service.create(new RentalRequest(customer.id(), carId, today, end)));
        assertTrue(cars.getStatus(carId, today, end).available());
    }
}

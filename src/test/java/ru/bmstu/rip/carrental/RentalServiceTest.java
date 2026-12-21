package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.entity.CarStatus;
import ru.bmstu.rip.carrental.entity.Rental;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.exception.ResourceNotFoundException;
import ru.bmstu.rip.carrental.repository.RentalRepository;
import ru.bmstu.rip.carrental.service.CarService;
import ru.bmstu.rip.carrental.service.RentalService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Transactional
class RentalServiceTest extends PostgresTest {
    @Autowired private Clock clock;
    @Autowired private RentalRepository repository;
    @Autowired private CarService cars;
    @Autowired private RentalService rentals;
    private LocalDate today;
    private LocalDate end;
    private long carId;
    private long customerId;

    @BeforeEach
    void prepare() {
        today = LocalDate.now(clock);
        end = today.plusDays(4);
        carId = cars.create(car("2500.50")).id();
        customerId = rentals.createCustomer(new CustomerRequest("Анна", "anna" + carId + "@example.com", "LIC" + carId)).id();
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
        Rental booking = repository.findById(rental.id()).orElseThrow();
        LocalDate tomorrow = today.plusDays(1);
        assertThrows(ConflictException.class, () -> booking.cancel(tomorrow));
        booking.returnCar(tomorrow);
        assertEquals(Rental.Status.RETURNED, rentals.get(rental.id()).status());
        assertTrue(cars.getStatus(carId, tomorrow, end).available());
        assertThrows(ConflictException.class, () -> booking.returnCar(tomorrow));
    }

    @Test
    void historySurvivesArchivingTheCar() {
        var rental = rentals.create(new RentalRequest(customerId, carId, today, end));
        rentals.returnCar(rental.id());
        cars.delete(carId);
        repository.flush();
        var history = rentals.findByCustomer(customerId);
        assertEquals(carId, history.getFirst().carId());
        assertEquals(Rental.Status.RETURNED, history.getFirst().status());
        assertThrows(ResourceNotFoundException.class, () -> cars.get(carId));
    }
}

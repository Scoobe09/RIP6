package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.entity.CarStatus;
import ru.bmstu.rip.carrental.exception.CarNotFoundException;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.repository.CarRepository;
import ru.bmstu.rip.carrental.repository.CarStatusRepository;
import ru.bmstu.rip.carrental.service.CarService;
import ru.bmstu.rip.carrental.service.RentalService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarServiceTest extends PostgresTest {
    @Autowired private CarService cars;
    @Autowired private RentalService rentals;
    @Autowired private CarRepository repository;
    @Autowired private CarStatusRepository statuses;
    @Autowired private TransactionTemplate transactions;
    @Autowired private Clock clock;
    private LocalDate today;

    @BeforeEach
    void prepare() {
        today = LocalDate.now(clock);
    }

    private long createCar(String number) {
        return cars.create(new CarRequest("Lada", "Vesta", 2024, number, "Economy", new BigDecimal("3000.00"))).id();
    }

    private long customer(long id) {
        return rentals.createCustomer(new CustomerRequest("Анна", "test" + id + "@example.com", "TEST" + id)).id();
    }

    @Test
    void carAndStatusAreRolledBackTogether() {
        AtomicLong id = new AtomicLong();
        transactions.executeWithoutResult(tx -> {
            id.set(createCar("А011ТТ77"));
            repository.flush();
            assertTrue(statuses.existsById(id.get()));
            tx.setRollbackOnly();
        });
        assertFalse(repository.existsById(id.get()));
        assertFalse(statuses.existsById(id.get()));
    }

    @Test
    void overlappingReservationsAreRejectedButAdjacentOnesAreAllowed() {
        long car = createCar("А012ТТ77");
        long customer = customer(car);
        LocalDate start = today.plusDays(1);
        LocalDate end = today.plusDays(4);
        rentals.create(new RentalRequest(customer, car, start, end));
        assertTrue(cars.getStatus(car, null, null).available());
        assertFalse(cars.getStatus(car, today, start.plusDays(1)).available());
        assertThrows(ConflictException.class, () -> rentals.create(new RentalRequest(customer, car, today, end.plusDays(1))));
        assertThrows(ConflictException.class, () -> rentals.create(new RentalRequest(customer, car, end.minusDays(1), end.plusDays(1))));
        rentals.create(new RentalRequest(customer, car, today, start));
        rentals.create(new RentalRequest(customer, car, end, end.plusDays(1)));
    }

    @Test
    void bookingBlocksDeletionAndMaintenanceUntilCancellation() {
        long car = createCar("А013ТТ77");
        var booking = rentals.create(new RentalRequest(customer(car), car, today, today.plusDays(2)));
        assertThrows(ConflictException.class, () -> cars.changeStatus(car, CarStatus.State.MAINTENANCE));
        assertThrows(ConflictException.class, () -> cars.delete(car));
        rentals.cancel(booking.id());
        cars.changeStatus(car, CarStatus.State.MAINTENANCE);
        assertFalse(cars.getStatus(car, null, null).available());
    }

    @Test
    void searchExcludesBusyCarsAndCarsUnderMaintenance() {
        long busy = createCar("А014ТТ77");
        long available = createCar("А015ТТ77");
        long maintenance = createCar("А016ТТ77");
        LocalDate start = today.plusDays(1);
        LocalDate end = start.plusDays(2);
        rentals.create(new RentalRequest(customer(busy), busy, start, end));
        cars.changeStatus(maintenance, CarStatus.State.MAINTENANCE);
        assertThrows(ConflictException.class, () -> cars.changeStatus(busy, CarStatus.State.MAINTENANCE));
        var found = cars.findAll("lada", "ECONOMY", start, end);
        assertTrue(found.contains(cars.get(available)));
        assertFalse(found.contains(cars.get(busy)));
        assertFalse(found.contains(cars.get(maintenance)));
    }

    @Test
    void archivedCarIsHiddenAndItsNumberCanBeUsedAgain() {
        long car = createCar("А017ТТ77");
        cars.delete(car);
        assertThrows(CarNotFoundException.class, () -> cars.get(car));
        assertTrue(repository.existsById(car));
        long replacement = createCar("А017ТТ77");
        assertEquals("А017ТТ77", cars.get(replacement).registrationNumber());
    }
}

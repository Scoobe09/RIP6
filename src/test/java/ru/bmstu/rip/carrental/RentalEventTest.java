package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.event.RentalEventPublisher;
import ru.bmstu.rip.carrental.service.CarService;
import ru.bmstu.rip.carrental.service.RentalService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RentalEventTest extends PostgresTest {
    @Autowired private CarService cars;
    @Autowired private RentalService rentals;
    @Autowired private RentalEventPublisher publisher;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;
    @Autowired private Clock clock;

    @BeforeEach
    void publishPendingEvents() {
        // В тестовом профиле планировщик отключён. Момент отправки выбирает тест.
        await().atMost(Duration.ofSeconds(20)).until(() -> {
            publisher.publish();
            return jdbc.queryForObject("SELECT count(*) FROM rental_outbox", Integer.class) == 0;
        });
    }

    private RentalRequest request(String number) {
        long car = cars.create(new CarRequest("Ford", "Focus", 2018, number, "Economy",
                new BigDecimal("2250.00"))).id();
        long customer = rentals.createCustomer(new CustomerRequest("Иван", number + "@example.com", number)).id();
        LocalDate today = LocalDate.now(clock);
        return new RentalRequest(customer, car, today, today.plusDays(3));
    }

    private List<String> pending(long car) {
        return jdbc.queryForList("SELECT event_type FROM rental_outbox WHERE car_id = ? ORDER BY id", String.class, car);
    }

    private void waitForEvent(long car, String type) {
        await().atMost(Duration.ofSeconds(15)).until(() -> jdbc.queryForObject(
                "SELECT count(*) FROM car_rental_events WHERE car_id = ? AND event_type = ?",
                Integer.class, car, type) == 1);
    }

    @Test
    void bookingAndReturnReachCalendarThroughKafka() {
        var rental = rentals.create(request("EV411"));
        long car = rental.carId();
        assertEquals(List.of("CarRented"), pending(car));
        assertTrue(cars.getCalendar(car).isEmpty());
        assertFalse(cars.getStatus(car, null, null).available());

        publisher.publish();
        waitForEvent(car, "CarRented");
        assertTrue(pending(car).isEmpty());
        assertEquals(rental.id(), cars.getCalendar(car).getFirst().rentalId());

        rentals.returnCar(rental.id());
        assertEquals(List.of("CarReturned"), pending(car));
        assertTrue(cars.getStatus(car, null, null).available());
        publisher.publish();
        waitForEvent(car, "CarReturned");
        assertTrue(cars.getCalendar(car).isEmpty());
    }

    @Test
    void cancellationWaitsForPublicationOfItsBooking() {
        var rental = rentals.create(request("EV412"));
        rentals.cancel(rental.id());
        long car = rental.carId();
        assertEquals(List.of("CarRented", "RentalCancelled"), pending(car));
        publisher.publish();
        assertEquals(List.of("RentalCancelled"), pending(car));
        publisher.publish();
        waitForEvent(car, "RentalCancelled");
        waitForEvent(car, "CarRented");
        assertTrue(cars.getCalendar(car).isEmpty());
    }

    @Test
    void rollbackOfBookingLeavesNoMessage() {
        var request = request("EV413");
        transactions.executeWithoutResult(tx -> {
            rentals.create(request);
            assertEquals(List.of("CarRented"), pending(request.carId()));
            tx.setRollbackOnly();
        });
        assertTrue(pending(request.carId()).isEmpty());
        assertTrue(rentals.findByCustomer(request.customerId()).isEmpty());
    }

    @Test
    void rollbackOfCancellationKeepsOriginalEvent() {
        var rental = rentals.create(request("EV414"));
        transactions.executeWithoutResult(tx -> {
            rentals.cancel(rental.id());
            assertEquals(List.of("CarRented", "RentalCancelled"), pending(rental.carId()));
            tx.setRollbackOnly();
        });
        assertEquals(List.of("CarRented"), pending(rental.carId()));
    }

    @Test
    void retryAfterSendButBeforeCommitReusesEventId() {
        var rental = rentals.create(request("EV415"));
        long car = rental.carId();
        UUID eventId = jdbc.queryForObject("SELECT event_id FROM rental_outbox WHERE car_id = ?", UUID.class, car);
        transactions.executeWithoutResult(tx -> {
            publisher.publish();
            assertTrue(pending(car).isEmpty());
            tx.setRollbackOnly();
        });
        assertEquals(List.of("CarRented"), pending(car));
        publisher.publish();
        waitForEvent(car, "CarRented");
        assertEquals(eventId, jdbc.queryForObject("SELECT event_id FROM car_rental_events WHERE car_id = ?",
                UUID.class, car));
        assertEquals(1, cars.getCalendar(car).size());
        assertTrue(pending(car).isEmpty());
    }
}

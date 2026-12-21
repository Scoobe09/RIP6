package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.entity.Rental;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.service.CarService;
import ru.bmstu.rip.carrental.service.RentalService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RentalTransactionTest extends PostgresTest {
    @Autowired private CarService cars;
    @Autowired private RentalService rentals;
    @Autowired private Clock clock;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcTemplate jdbc;

    private RentalRequest prepare(String number) {
        var car = cars.create(new CarRequest("Kia", "Rio", 2021, number, "Economy", new BigDecimal("2000.00")));
        var client = rentals.createCustomer(new CustomerRequest("Анна", number + "@example.com", number));
        LocalDate today = LocalDate.now(clock);
        return new RentalRequest(client.id(), car.id(), today, today.plusDays(4));
    }

    @Test
    void failureAfterInsertRollsBackBookingAndAvailability() {
        var request = prepare("T111AA77");
        assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(tx -> {
            rentals.create(request);
            assertFalse(cars.getStatus(request.carId(), null, null).available());
            throw new IllegalStateException("Сбой до фиксации транзакции");
        }));
        assertTrue(rentals.findByCustomer(request.customerId()).isEmpty());
        assertTrue(cars.getStatus(request.carId(), null, null).available());
    }

    @Test
    void rollbackOfCancellationKeepsDatesOccupied() {
        var request = prepare("T222AA77");
        var booking = rentals.create(request);
        transactions.executeWithoutResult(tx -> {
            rentals.cancel(booking.id());
            assertTrue(cars.getStatus(request.carId(), null, null).available());
            tx.setRollbackOnly();
        });
        assertEquals(Rental.Status.BOOKED, rentals.get(booking.id()).status());
        assertFalse(cars.getStatus(request.carId(), null, null).available());
    }

    @Test
    void concurrentRequestsProduceOnlyOneBooking() throws Exception {
        var request = prepare("T333AA77");
        var start = new CyclicBarrier(2);
        Callable<Boolean> attempt = () -> {
            start.await(5, TimeUnit.SECONDS);
            try {
                rentals.create(request);
                return true;
            } catch (ConflictException ex) {
                return false;
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(attempt);
            var second = pool.submit(attempt);
            assertNotEquals(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        }
        assertEquals(1, rentals.findByCustomer(request.customerId()).size());
    }

    @Test
    void databaseRejectsOverlapsEvenForDirectInserts() {
        var request = prepare("T444AA77");
        var booking = rentals.create(request);
        String sql = """
                insert into rentals(customer_id, car_id, start_date, end_date, status, total_cost)
                select customer_id, car_id, start_date + 1, end_date + 1, 'BOOKED', total_cost
                from rentals where id = ?
                """;
        var error = assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(sql, booking.id()));
        assertTrue(error.getMostSpecificCause().getMessage().contains("no_overlapping_rentals"));
        rentals.cancel(booking.id());
        assertEquals(1, jdbc.update(sql, booking.id()));
    }
}

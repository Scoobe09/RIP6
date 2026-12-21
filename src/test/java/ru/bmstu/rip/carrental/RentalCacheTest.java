package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.dto.response.RentalResponse;
import ru.bmstu.rip.carrental.exception.ResourceNotFoundException;
import ru.bmstu.rip.carrental.service.CarService;
import ru.bmstu.rip.carrental.service.RentalService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ru.bmstu.rip.carrental.entity.Rental.Status.BOOKED;
import static ru.bmstu.rip.carrental.entity.Rental.Status.CANCELLED;
import static ru.bmstu.rip.carrental.entity.Rental.Status.RETURNED;

class RentalCacheTest extends PostgresTest {
    @Autowired private RentalService rentals;
    @Autowired private CarService cars;
    @Autowired private TransactionTemplate transactions;
    @Autowired private Clock clock;

    private long customer(String number) {
        return rentals.createCustomer(new CustomerRequest("Иван", number + "@example.com", number)).id();
    }

    private RentalResponse book(long customerId) {
        var car = cars.create(new CarRequest("Ford", "Focus", 2019, "RC" + customerId,
                "Economy", new BigDecimal("1850.50")));
        LocalDate today = LocalDate.now(clock);
        return rentals.create(new RentalRequest(customerId, car.id(), today, today.plusDays(2)));
    }

    private String history(long id) {
        return "rip6:customer:" + id + ":rentals";
    }

    @Test
    void rentalAndHistoryAreReadFromRedisWithoutSql() {
        long id = customer("CACHE401");
        var rental = book(id);
        var key = "rip6:rental:" + rental.id();
        assertEquals(rental, rentals.get(rental.id()));
        assertEquals(List.of(rental), rentals.findByCustomer(id));
        assertTrue(redis.getExpire(key) > 0 && redis.getExpire(key) <= 300);
        assertTrue(redis.getExpire(history(id)) > 0 && redis.getExpire(history(id)) <= 120);
        String json = redis.opsForValue().get(history(id));
        assertFalse(json.contains("CACHE401"));
        assertFalse(json.contains("email"));
        assertFalse(json.contains("Иван"));

        long before = statementCount();
        assertEquals(rental, rentals.get(rental.id()));
        assertEquals(List.of(rental), rentals.findByCustomer(id));
        assertEquals(before, statementCount());
    }

    @Test
    void bookingAndCancellationOnlyEvictThisCustomersHistory() {
        long id = customer("CACHE402");
        long other = customer("CACHE403");
        assertTrue(rentals.findByCustomer(id).isEmpty());
        assertTrue(rentals.findByCustomer(other).isEmpty());
        assertEquals("[]", redis.opsForValue().get(history(id)));
        var rental = book(id);
        assertFalse(redis.hasKey(history(id)));
        assertTrue(redis.hasKey(history(other)));
        assertEquals(BOOKED, rentals.get(rental.id()).status());
        assertEquals(List.of(rental), rentals.findByCustomer(id));
        rentals.cancel(rental.id());
        assertFalse(redis.hasKey("rip6:rental:" + rental.id()));
        assertFalse(redis.hasKey(history(id)));
        assertTrue(redis.hasKey(history(other)));
        assertEquals(CANCELLED, rentals.get(rental.id()).status());
        assertEquals(CANCELLED, rentals.findByCustomer(id).getFirst().status());
    }

    @Test
    void returnReleasesDatesAndRefreshesBothViews() {
        long id = customer("CACHE404");
        var rental = book(id);
        rentals.get(rental.id());
        rentals.findByCustomer(id);
        assertFalse(cars.getStatus(rental.carId(), null, null).available());
        rentals.returnCar(rental.id());
        assertFalse(redis.hasKey("rip6:rental:" + rental.id()));
        assertFalse(redis.hasKey(history(id)));
        assertEquals(RETURNED, rentals.get(rental.id()).status());
        assertEquals(RETURNED, rentals.findByCustomer(id).getFirst().status());
        assertTrue(cars.getStatus(rental.carId(), null, null).available());
    }

    @Test
    void rolledBackCancellationKeepsBookingInCache() {
        long id = customer("CACHE405");
        var rental = book(id);
        rentals.get(rental.id());
        rentals.findByCustomer(id);
        transactions.executeWithoutResult(tx -> {
            rentals.cancel(rental.id());
            assertEquals(CANCELLED, rentals.get(rental.id()).status());
            assertEquals(CANCELLED, rentals.findByCustomer(id).getFirst().status());
            tx.setRollbackOnly();
        });
        long before = statementCount();
        assertEquals(BOOKED, rentals.get(rental.id()).status());
        assertEquals(List.of(rental), rentals.findByCustomer(id));
        assertEquals(before, statementCount());
    }

    @Test
    void missingRecordsAreNotCachedAsEmptyResults() {
        long missing = Long.MAX_VALUE;
        assertThrows(ResourceNotFoundException.class, () -> rentals.get(missing));
        assertThrows(ResourceNotFoundException.class, () -> rentals.findByCustomer(missing));
        assertFalse(redis.hasKey("rip6:rental:" + missing));
        assertFalse(redis.hasKey(history(missing)));
    }
}

package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import ru.bmstu.rip.carrental.cache.RedisCache;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.response.CarResponse;
import ru.bmstu.rip.carrental.exception.CarNotFoundException;
import ru.bmstu.rip.carrental.service.CarService;
import tools.jackson.core.type.TypeReference;

import java.math.BigDecimal;
import java.time.Duration;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarCacheTest extends PostgresTest {
    @Autowired private CarService cars;
    @Autowired private TransactionTemplate transactions;
    @Autowired private RedisCache cache;

    private CarRequest car(String number, String rate) {
        return new CarRequest("Kia", "Rio", 2021, number, "Economy", new BigDecimal(rate));
    }

    @Test
    void repeatedReadsSkipSqlUntilExpiry() {
        var car = cars.create(car("А301ХХ77", "2500.50"));
        String key = "rip6:car:" + car.id();
        long before = statementCount();
        assertEquals(car, cars.get(car.id()));
        var catalog = cars.findAll(null, null, null, null);
        assertTrue(catalog.contains(car));
        long after = statementCount();
        assertTrue(after > before);
        assertTrue(redis.getExpire(key) > 0 && redis.getExpire(key) <= 600);
        assertTrue(redis.getExpire("rip6:cars") > 0 && redis.getExpire("rip6:cars") <= 60);

        assertEquals(car, cars.get(car.id()));
        assertEquals(catalog, cars.findAll(null, null, null, null));
        assertEquals(after, statementCount());

        redis.expire(key, Duration.ofMillis(100));
        await().atMost(Duration.ofSeconds(3)).until(() -> !redis.hasKey(key));
        assertEquals(car, cars.get(car.id()));
        assertTrue(statementCount() > after);
        assertTrue(redis.getExpire(key) > 0);
    }

    @Test
    void catalogAndCardFollowCommittedChanges() {
        cars.findAll(null, null, null, null);
        var car = cars.create(car("А302ХХ77", "2000.00"));
        String key = "rip6:car:" + car.id();
        assertFalse(redis.hasKey("rip6:cars"));
        cars.get(car.id());
        cars.findAll(null, null, null, null);
        var updated = cars.update(car.id(), car("А302ХХ77", "2150.00"));
        assertFalse(redis.hasKey(key));
        assertFalse(redis.hasKey("rip6:cars"));
        assertEquals(updated, cars.get(car.id()));
        assertTrue(cars.findAll(null, null, null, null).contains(updated));

        cars.delete(car.id());
        assertFalse(redis.hasKey(key));
        assertFalse(redis.hasKey("rip6:cars"));
        assertThrows(CarNotFoundException.class, () -> cars.get(car.id()));
        assertFalse(redis.hasKey(key));
    }

    @Test
    void rollbackDoesNotPublishTemporaryRateOrEvictCard() {
        var car = cars.create(car("А303ХХ77", "3000.00"));
        String key = "rip6:car:" + car.id();
        cars.get(car.id());
        transactions.executeWithoutResult(tx -> {
            var changed = cars.update(car.id(), car("А303ХХ77", "3100.00"));
            assertEquals(changed, cars.get(car.id()));
            tx.setRollbackOnly();
        });
        assertTrue(redis.hasKey(key));
        assertEquals(car, cars.get(car.id()));
    }

    @Test
    void lateReadCannotRestoreAnOldRateAfterUpdate() {
        var car = cars.create(car("А304ХХ77", "3000.00"));
        String key = "rip6:car:" + car.id();
        cache.get(key, Duration.ofMinutes(10), new TypeReference<CarResponse>() {}, () -> {
            cars.update(car.id(), car("А304ХХ77", "3500.00"));
            return car;
        });
        assertFalse(redis.hasKey(key));
        assertEquals(new BigDecimal("3500.00"), cars.get(car.id()).dailyRate());
    }

    @Test
    void brokenJsonIsDiscardedAndFiltersBypassCatalog() {
        var car = cars.create(car("А305ХХ77", "1800.00"));
        String key = "rip6:car:" + car.id();
        for (String invalid : new String[]{"{bad json", "null"}) {
            redis.opsForValue().set(key, invalid, Duration.ofSeconds(30));
            assertEquals(car, cars.get(car.id()));
            assertFalse(redis.hasKey(key));
        }
        assertTrue(cars.findAll("kia", null, null, null).contains(car));
        assertFalse(redis.hasKey("rip6:cars"));
    }
}

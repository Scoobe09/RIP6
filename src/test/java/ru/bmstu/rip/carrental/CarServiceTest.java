package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.entity.CarStatus;
import ru.bmstu.rip.carrental.exception.CarNotFoundException;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.repository.InMemoryCarRepository;
import ru.bmstu.rip.carrental.service.CarService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarServiceTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-03-01T10:00:00Z"), ZoneOffset.UTC);
    private final CarService service = new CarService(new InMemoryCarRepository(), clock);
    private final LocalDate today = LocalDate.now(clock);
    private final LocalDate tomorrow = today.plusDays(1);
    private final BigDecimal rate = new BigDecimal("3000.00");
    private long id;

    @BeforeEach
    void addCar() {
        id = service.create(new CarRequest("Lada", "Vesta", 2024, "М123АА77", "Economy", rate)).id();
    }

    @Test
    void overlappingReservationsAreRejectedButAdjacentOnesAreAllowed() {
        LocalDate end = today.plusDays(4);
        assertEquals(rate, service.reserve(id, tomorrow, end));
        assertTrue(service.getStatus(id, null, null).available());
        assertFalse(service.getStatus(id, today, tomorrow.plusDays(1)).available());
        assertTrue(service.findAll(null, null, tomorrow, end).isEmpty());

        assertThrows(ConflictException.class, () -> service.reserve(id, tomorrow, end));
        assertThrows(ConflictException.class, () -> service.reserve(id, today, end.plusDays(1)));
        assertThrows(ConflictException.class, () -> service.reserve(id, end.minusDays(1), end.plusDays(1)));
        assertEquals(rate, service.reserve(id, today, tomorrow));
        assertEquals(rate, service.reserve(id, end, end.plusDays(1)));
    }

    @Test
    void activeReservationBlocksMaintenanceAndDeletionUntilRelease() {
        service.reserve(id, today, tomorrow);
        assertFalse(service.getStatus(id, null, null).available());
        assertThrows(ConflictException.class, () -> service.changeStatus(id, CarStatus.State.MAINTENANCE));
        assertThrows(ConflictException.class, () -> service.delete(id));

        service.release(id, today, tomorrow);
        assertTrue(service.getStatus(id, today, tomorrow).available());
        service.changeStatus(id, CarStatus.State.MAINTENANCE);
        assertThrows(ConflictException.class, () -> service.reserve(id, today, tomorrow));
    }

    @Test
    void futureReservationBlocksMaintenanceButDoesNotAffectOtherCars() {
        long otherId = service.create(new CarRequest("Kia", "Rio", 2022, "К001АМ77", "Economy", rate)).id();
        LocalDate end = tomorrow.plusDays(3);
        service.reserve(id, tomorrow, end);
        assertThrows(ConflictException.class, () -> service.changeStatus(id, CarStatus.State.MAINTENANCE));
        assertEquals(otherId, service.findAll(null, null, tomorrow, end).getFirst().id());
        assertEquals(rate, service.reserve(otherId, tomorrow, end));
    }

    @Test
    void cannotReserveMissingCarOrInvalidDates() {
        assertThrows(CarNotFoundException.class, () -> service.reserve(999, today, tomorrow));
        assertThrows(IllegalArgumentException.class, () -> service.reserve(id, today.minusDays(1), tomorrow));
        assertThrows(IllegalArgumentException.class, () -> service.reserve(id, today, today));
    }
}

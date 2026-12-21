package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import reactor.test.StepVerifier;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.response.BookedPeriod;
import ru.bmstu.rip.carrental.event.RentalEvent;
import ru.bmstu.rip.carrental.exception.CarNotFoundException;
import ru.bmstu.rip.carrental.service.CarService;
import ru.bmstu.rip.carrental.stream.CalendarStream;
import ru.bmstu.rip.carrental.stream.LiveUpdates;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static ru.bmstu.rip.carrental.event.RentalEvent.Type.CarRented;
import static ru.bmstu.rip.carrental.event.RentalEvent.Type.CarReturned;

class CalendarStreamTest extends PostgresTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(12);

    @Autowired private CarService cars;
    @Autowired private CalendarStream calendar;
    @Autowired private LiveUpdates updates;
    @Autowired private ObjectMapper mapper;
    @Autowired private KafkaTemplate<String, String> kafka;
    @Autowired private Clock clock;
    @Value("${rental.events.topic}") private String topic;

    private long createCar(String number) {
        return cars.create(new CarRequest("Kia", "Rio", 2021, number, "Economy", new BigDecimal("2500"))).id();
    }

    private void send(RentalEvent event) {
        kafka.send(topic, Long.toString(event.carId()), mapper.writeValueAsString(event));
    }

    @Test
    void calendarFollowsBookingsAndReturnsWithoutDuplicates() {
        long car = createCar("SS501");
        LocalDate start = LocalDate.now(clock);
        LocalDate end = start.plusDays(2);
        var booked = new RentalEvent(UUID.randomUUID(), CarRented, 95001, car, start, end);
        var returned = new RentalEvent(UUID.randomUUID(), CarReturned, 95001, car, start, end);

        StepVerifier.create(calendar.watch(car))
                .assertNext(event -> {
                    assertEquals("calendar", event.event());
                    assertEquals(List.of(), event.data());
                })
                .then(() -> send(booked))
                .assertNext(event -> assertEquals(List.of(new BookedPeriod(95001, start, end)), event.data()))
                .then(() -> send(booked))
                .then(() -> updates.signal("rip6:watch:calendar:" + car))
                .then(() -> send(returned))
                .assertNext(event -> assertEquals(List.of(), event.data()))
                .thenCancel()
                .verify(TIMEOUT);
    }

    @Test
    void reconnectReadsCurrentCalendar() {
        long car = createCar("SS502");
        LocalDate start = LocalDate.now(clock).plusDays(1);
        var booked = new RentalEvent(UUID.randomUUID(), CarRented, 95002, car, start, start.plusDays(3));
        var stream = calendar.watch(car);
        StepVerifier.create(stream)
                .expectNextMatches(event -> event.data().isEmpty())
                .then(() -> send(booked))
                .expectNextMatches(event -> event.data().size() == 1)
                .thenCancel().verify(TIMEOUT);

        StepVerifier.create(stream)
                .expectNextMatches(event -> event.data().getFirst().rentalId() == 95002)
                .thenCancel().verify(TIMEOUT);
    }

    @Test
    void databaseReadIsDeferredAndRunsOffTheSubscribingThread() {
        var calls = new AtomicInteger();
        var reader = new AtomicReference<Thread>();
        Thread caller = Thread.currentThread();
        var snapshot = LiveUpdates.snapshot(() -> {
            reader.set(Thread.currentThread());
            return calls.incrementAndGet();
        });
        var stream = updates.watch("rip6:test:lazy", "test", snapshot);
        assertEquals(0, calls.get());
        StepVerifier.create(stream)
                .expectNextMatches(event -> event.data() == 1)
                .thenCancel().verify(TIMEOUT);
        assertNotSame(caller, reader.get());
        assertEquals(1, calls.get());
    }

    @Test
    void archiveEndsAnAlreadyOpenStream() {
        long car = createCar("SS503");
        StepVerifier.create(calendar.watch(car))
                .expectNextMatches(event -> event.data().isEmpty())
                .then(() -> cars.delete(car))
                .then(() -> updates.signal("rip6:watch:calendar:" + car))
                .expectComplete().verify(TIMEOUT);
    }

    @Test
    void missingOrInvalidCarDoesNotOpenAnEmptyCalendar() {
        StepVerifier.create(calendar.watch(0))
                .expectError(IllegalArgumentException.class).verify(TIMEOUT);
        StepVerifier.create(calendar.watch(Long.MAX_VALUE))
                .expectError(CarNotFoundException.class).verify(TIMEOUT);
    }
}

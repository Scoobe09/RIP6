package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.dto.response.RentalStatusResponse;
import ru.bmstu.rip.carrental.exception.ResourceNotFoundException;
import ru.bmstu.rip.carrental.service.CarService;
import ru.bmstu.rip.carrental.service.RentalService;
import ru.bmstu.rip.carrental.stream.RentalStream;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ru.bmstu.rip.carrental.entity.Rental.Status.BOOKED;
import static ru.bmstu.rip.carrental.entity.Rental.Status.CANCELLED;
import static ru.bmstu.rip.carrental.entity.Rental.Status.RETURNED;

class RentalStreamTest extends PostgresTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Autowired private CarService cars;
    @Autowired private RentalService rentals;
    @Autowired private RentalStream stream;
    @Autowired private TransactionTemplate transactions;
    @Autowired private ReactiveStringRedisTemplate receiver;
    @Autowired private MockMvc mvc;
    @Autowired private Clock clock;

    private long book(String number, int offset) {
        long car = cars.create(new CarRequest("Ford", "Focus", 2018, number, "Economy",
                new BigDecimal("2300.00"))).id();
        long customer = rentals.createCustomer(new CustomerRequest("Анна", number + "@example.com", number)).id();
        LocalDate start = LocalDate.now(clock).plusDays(offset);
        return rentals.create(new RentalRequest(customer, car, start, start.plusDays(2))).id();
    }

    @Test
    void currentStatusUsesTheSameDatesAsTheRentalOperations() throws Exception {
        long id = book("SS511", 2);
        var result = mvc.perform(get("/api/rentals/{id}/status", id))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rentalId").value(id))
                .andExpect(jsonPath("$.status").value("BOOKED"))
                .andExpect(jsonPath("$.canCancel").value(true))
                .andExpect(jsonPath("$.canReturn").value(false));
    }

    @Test
    void cancellationSendsFinalStatusAndClosesConnection() {
        long id = book("SS512", 1);
        StepVerifier.create(stream.watch(id))
                .assertNext(event -> {
                    assertEquals("rental", event.event());
                    assertEquals(new RentalStatusResponse(id, BOOKED, true, false), event.data());
                })
                .then(() -> rentals.cancel(id))
                .assertNext(event -> assertEquals(new RentalStatusResponse(id, CANCELLED, false, false), event.data()))
                .expectComplete().verify(TIMEOUT);
    }

    @Test
    void returnClosesStreamAndReconnectOnlyShowsTheFinalState() {
        long id = book("SS513", 0);
        var terminal = new RentalStatusResponse(id, RETURNED, false, false);
        var statuses = stream.watch(id).mapNotNull(ServerSentEvent::data);
        StepVerifier.create(statuses)
                .expectNext(new RentalStatusResponse(id, BOOKED, true, true))
                .then(() -> rentals.returnCar(id))
                .expectNext(terminal)
                .expectComplete().verify(TIMEOUT);
        StepVerifier.create(statuses)
                .expectNext(terminal)
                .expectComplete().verify(TIMEOUT);
    }

    @Test
    void rollbackDoesNotSendRedisNotification() {
        long id = book("SS514", 0);
        String channel = "rip6:watch:rental:" + id;
        var messages = receiver.listenToChannelLater(channel)
                .flatMapMany(events -> events.map(event -> event.getMessage()).startWith("ready"))
                .publishOn(Schedulers.boundedElastic());

        StepVerifier.create(messages)
                .expectNext("ready")
                .then(() -> transactions.executeWithoutResult(tx -> {
                    rentals.cancel(id);
                    tx.setRollbackOnly();
                }))
                .then(() -> redis.convertAndSend(channel, "end"))
                .expectNext("end")
                .thenCancel().verify(TIMEOUT);
        assertEquals(BOOKED, rentals.getStatus(id).status());
    }

    @Test
    void otherRentalsDoNotChangeTheSelectedBooking() {
        long first = book("SS515", 0);
        long second = book("SS516", 0);
        StepVerifier.create(stream.watch(first).mapNotNull(ServerSentEvent::data))
                .expectNext(new RentalStatusResponse(first, BOOKED, true, true))
                .then(() -> rentals.cancel(second))
                .then(() -> rentals.returnCar(first))
                .expectNext(new RentalStatusResponse(first, RETURNED, false, false))
                .expectComplete().verify(TIMEOUT);
    }

    @Test
    void invalidAndMissingRentalsFailBeforeFirstUpdate() {
        StepVerifier.create(stream.snapshot(-1))
                .expectError(IllegalArgumentException.class).verify(TIMEOUT);
        StepVerifier.create(stream.watch(Long.MAX_VALUE))
                .expectError(ResourceNotFoundException.class).verify(TIMEOUT);
    }
}

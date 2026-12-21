package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.response.BookedPeriod;
import ru.bmstu.rip.carrental.event.RentalEvent;
import ru.bmstu.rip.carrental.service.CarService;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ru.bmstu.rip.carrental.event.RentalEvent.Type.CarRented;
import static ru.bmstu.rip.carrental.event.RentalEvent.Type.CarReturned;
import static ru.bmstu.rip.carrental.event.RentalEvent.Type.RentalCancelled;

class CarCalendarTest extends PostgresTest {
    @Autowired private CarService cars;
    @Autowired private KafkaTemplate<String, String> kafka;
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;
    @Autowired private MockMvc mvc;
    @Value("${rental.events.topic}") private String topic;

    private long createCar(String number) {
        return cars.create(new CarRequest("Kia", "Rio", 2021, number, "Economy", new BigDecimal("2500"))).id();
    }

    private RentalEvent event(RentalEvent.Type type, long car, long rental, int offset) {
        LocalDate start = LocalDate.now(clock).plusDays(offset);
        return new RentalEvent(UUID.randomUUID(), type, rental, car, start, start.plusDays(2));
    }

    private void send(RentalEvent event) throws Exception {
        kafka.send(topic, Long.toString(event.carId()), mapper.writeValueAsString(event))
                .get(15, TimeUnit.SECONDS);
    }

    private ResultActions calendar(long car) throws Exception {
        var result = mvc.perform(get("/api/cars/{id}/calendar", car))
                .andExpect(request().asyncStarted()).andReturn();
        return mvc.perform(asyncDispatch(result));
    }

    private int count(long car) {
        return jdbc.queryForObject("SELECT count(*) FROM car_rental_events WHERE car_id = ?", Integer.class, car);
    }

    @Test
    void duplicateBookingAppearsOnceAndReturnReleasesDates() throws Exception {
        long car = createCar("KA401");
        var booking = event(CarRented, car, 90001, 0);
        send(booking);
        send(booking);
        send(event(CarRented, car, 90001, 0));
        send(event(CarRented, car, 90002, 5));
        await().atMost(Duration.ofSeconds(15)).until(() -> cars.getCalendar(car).size() == 2);
        assertEquals(2, count(car));
        calendar(car)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rentalId").value(90001))
                .andExpect(jsonPath("$[0].startDate").value(booking.startDate().toString()))
                .andExpect(jsonPath("$[1].rentalId").value(90002));

        send(event(CarReturned, car, 90001, 0));
        await().atMost(Duration.ofSeconds(10)).until(() -> count(car) == 3);
        assertEquals(List.of(90002L), cars.getCalendar(car).stream().map(BookedPeriod::rentalId).toList());
    }

    @Test
    void lateBookingDoesNotReopenCancelledRental() throws Exception {
        long car = createCar("KA402");
        send(event(RentalCancelled, car, 90003, 2));
        send(event(CarRented, car, 90003, 2));
        send(event(CarRented, car, 90004, -2));
        await().atMost(Duration.ofSeconds(15)).until(() -> count(car) == 3);
        assertEquals(List.of(), cars.getCalendar(car));
    }

    @Test
    void invalidMessageDoesNotBlockNextBookingOrAffectOtherCars() throws Exception {
        long car = createCar("KA403");
        long other = createCar("KA404");
        String key = Long.toString(car);
        kafka.send(topic, key, "{broken").get(15, TimeUnit.SECONDS);
        kafka.send(topic, key, "{}").get(15, TimeUnit.SECONDS);
        kafka.send(topic, key, mapper.writeValueAsString(event(CarRented, other, 90005, 0)))
                .get(15, TimeUnit.SECONDS);
        send(event(CarRented, car, 90006, 0));
        await().atMost(Duration.ofSeconds(15)).until(() -> count(car) == 1);
        assertEquals(0, count(other));
        assertEquals(90006L, cars.getCalendar(car).getFirst().rentalId());
    }

    @Test
    void calendarChecksCarIdAndHidesArchivedCars() throws Exception {
        long car = createCar("KA405");
        calendar(car)
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        cars.delete(car);
        calendar(car).andExpect(status().isNotFound());
        calendar(0).andExpect(status().isBadRequest());
    }
}

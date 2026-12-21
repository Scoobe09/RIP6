package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.LocalDate;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RentalControllerTest {
    private static final String CUSTOMERS = "/api/customers";
    private static final String RENTALS = "/api/rentals";
    private static final String CARS = "/api/cars";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Clock clock;

    private ResultActions send(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private long create(String path, String body) throws Exception {
        String location = send(path, body)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith(path + "/")))
                .andExpect(jsonPath("$.id").isNumber())
                .andReturn().getResponse().getHeader("Location");
        return Long.parseLong(location.substring(path.length() + 1));
    }

    private String customer(String email, String license) {
        return """
                {"name":"Анна Петрова","email":"%s","driverLicenseNumber":"%s"}
                """.formatted(email, license);
    }

    private String car(String number) {
        return """
                {"brand":"Skoda","model":"Octavia","year":2022,
                 "registrationNumber":"%s","carClass":"Comfort","dailyRate":2500.50}
                """.formatted(number);
    }

    private String booking(long customerId, long carId, LocalDate start, LocalDate end) {
        return """
                {"customerId":%d,"carId":%d,"startDate":"%s","endDate":"%s"}
                """.formatted(customerId, carId, start, end);
    }

    @Test
    void bookCancelAndReturnThroughApi() throws Exception {
        long carId = create(CARS, car("Е445АС77"));
        long customerId = create(CUSTOMERS, customer("petrova@example.com", "77 01 123456"));
        LocalDate today = LocalDate.now(clock);
        String body = booking(customerId, carId, today, today.plusDays(4));
        String carStatus = CARS + "/" + carId + "/status";

        long first = create(RENTALS, body);
        mvc.perform(get(RENTALS + "/" + first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BOOKED"))
                .andExpect(jsonPath("$.totalCost").value(10002.0))
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.carId").value(carId));
        mvc.perform(get(carStatus)).andExpect(jsonPath("$.available").value(false));
        send(RENTALS, booking(customerId, carId, today.plusDays(3), today.plusDays(6)))
                .andExpect(status().isConflict());

        mvc.perform(patch(RENTALS + "/" + first + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(get(carStatus)).andExpect(jsonPath("$.available").value(true));

        long second = create(RENTALS, body);
        mvc.perform(patch(RENTALS + "/" + second + "/return"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));
        mvc.perform(get(carStatus)).andExpect(jsonPath("$.available").value(true));
        mvc.perform(get(CUSTOMERS + "/" + customerId + "/rentals"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$[1].status").value("RETURNED"));
    }

    @Test
    void customerEmailAndLicenseAreUnique() throws Exception {
        long id = create(CUSTOMERS, customer("Olga@example.com", "12 34-567890"));
        mvc.perform(get(CUSTOMERS + "/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("olga@example.com"))
                .andExpect(jsonPath("$.driverLicenseNumber").doesNotExist());
        send(CUSTOMERS, customer("olga@example.com", "77776666")).andExpect(status().isConflict());
        send(CUSTOMERS, customer("other@example.com", "1234567890")).andExpect(status().isConflict());
        mvc.perform(get(CUSTOMERS + "/" + id + "/rentals")).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void invalidCustomerAndRentalFieldsReturn400() throws Exception {
        send(CUSTOMERS, customer("invalid", "!!!"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.email").exists())
                .andExpect(jsonPath("$.fields.driverLicenseNumber").exists());
        send(RENTALS, "{\"carId\":0}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.carId").exists())
                .andExpect(jsonPath("$.fields.customerId").exists())
                .andExpect(jsonPath("$.fields.startDate").exists());
        mvc.perform(get(RENTALS + "/0")).andExpect(status().isBadRequest());
    }

    @Test
    void datesMustBeInOrderAndCannotStartInThePast() throws Exception {
        long carId = create(CARS, car("А808НН99"));
        long customerId = create(CUSTOMERS, customer("dates@example.com", "7712340001"));
        LocalDate today = LocalDate.now(clock);
        send(RENTALS, booking(customerId, carId, today, today)).andExpect(status().isBadRequest());
        send(RENTALS, booking(customerId, carId, today.minusDays(1), today)).andExpect(status().isBadRequest());
        send(RENTALS, booking(customerId, 99999, today, today.plusDays(1))).andExpect(status().isNotFound());
        mvc.perform(get(CUSTOMERS + "/" + customerId + "/rentals")).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void missingRecordsReturn404() throws Exception {
        mvc.perform(get(RENTALS + "/99999")).andExpect(status().isNotFound());
        mvc.perform(patch(RENTALS + "/99999/cancel")).andExpect(status().isNotFound());
        mvc.perform(get(CUSTOMERS + "/99999/rentals"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").exists());
    }
}

package ru.bmstu.rip.carrental;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CarControllerTest extends PostgresTest {
    private static final String CARS = "/api/cars";
    private static final MediaType JSON = MediaType.APPLICATION_JSON;

    @Autowired
    private MockMvc mvc;

    private String car(String number) {
        return """
                {
                  "brand": "Kia", "model": "Rio", "year": 2021,
                  "registrationNumber": "%s", "carClass": "Economy", "dailyRate": 2500.50
                }
                """.formatted(number);
    }

    private String create(String number) throws Exception {
        return mvc.perform(post(CARS).contentType(JSON).content(car(number)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith(CARS + "/")))
                .andExpect(jsonPath("$.id").isNumber())
                .andReturn().getResponse().getHeader("Location");
    }

    @Test
    void createReadUpdateAndDelete() throws Exception {
        String url = create("а 123 вс-77");
        mvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationNumber").value("А123ВС77"))
                .andExpect(jsonPath("$.dailyRate").value(2500.50));

        mvc.perform(put(url).contentType(JSON).content(car("А123ВС77").replace("Rio", "Ceed")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("Ceed"));
        mvc.perform(get(url)).andExpect(jsonPath("$.model").value("Ceed"));

        mvc.perform(delete(url)).andExpect(status().isNoContent());
        mvc.perform(get(url)).andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").exists());
        mvc.perform(get(url + "/status")).andExpect(status().isNotFound());
    }

    @Test
    void maintenanceExcludesCarFromDateSearchAndSurvivesUpdate() throws Exception {
        String url = create("К101ММ77");
        mvc.perform(get(url + "/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.changedAt").exists())
                .andExpect(jsonPath("$.available").value(true));

        mvc.perform(patch(url + "/status").contentType(JSON).content("{\"status\":\"MAINTENANCE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        mvc.perform(put(url).contentType(JSON).content(car("К101ММ77"))).andExpect(status().isOk());

        mvc.perform(get(CARS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.registrationNumber == 'К101ММ77')]").isNotEmpty());

        String dates = "?startDate=2030-07-01&endDate=2030-07-05";
        mvc.perform(get(url + "/status" + dates))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MAINTENANCE"))
                .andExpect(jsonPath("$.available").value(false));
        mvc.perform(get(CARS + dates))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.registrationNumber == 'К101ММ77')]").isEmpty());

        mvc.perform(patch(url + "/status").contentType(JSON).content("{\"status\":\"AVAILABLE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
        mvc.perform(get(CARS + dates + "&brand=kia&carClass=economy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.registrationNumber == 'К101ММ77')]").isNotEmpty());
    }

    @Test
    void duplicatePlateIsRejectedOnCreateAndUpdate() throws Exception {
        create("В500АА99");
        String url = create("С600АА99");
        mvc.perform(post(CARS).contentType(JSON).content(car("в500 аа99")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
        mvc.perform(put(url).contentType(JSON).content(car("В500АА99")))
                .andExpect(status().isConflict());
        mvc.perform(get(url)).andExpect(jsonPath("$.registrationNumber").value("С600АА99"));
    }

    @Test
    void validationReportsFieldsAndRejectsBadTypes() throws Exception {
        mvc.perform(post(CARS).contentType(JSON).content("{\"brand\":\"  \",\"dailyRate\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.brand").exists())
                .andExpect(jsonPath("$.fields.dailyRate").exists())
                .andExpect(jsonPath("$.fields.year").exists());
        mvc.perform(post(CARS).contentType(JSON).content(car("А111ММ77").replace("2021", "2021.8")))
                .andExpect(status().isBadRequest());
        mvc.perform(put(CARS + "/1").contentType(JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.model").exists());
        mvc.perform(patch(CARS + "/1/status").contentType(JSON).content("{\"status\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(CARS).contentType(JSON).content("{")).andExpect(status().isBadRequest());
    }

    @Test
    void invalidIdOrPeriodReturns400() throws Exception {
        String url = create("М003ХХ99");
        mvc.perform(get(CARS + "/0")).andExpect(status().isBadRequest());
        mvc.perform(get(CARS + "/abc")).andExpect(status().isBadRequest());
        mvc.perform(get(url + "/status?startDate=2030-01-01")).andExpect(status().isBadRequest());
        mvc.perform(get(CARS + "?startDate=2030-01-05&endDate=2030-01-01")).andExpect(status().isBadRequest());
        mvc.perform(get(CARS + "?startDate=bad&endDate=2030-01-02")).andExpect(status().isBadRequest());
    }
}

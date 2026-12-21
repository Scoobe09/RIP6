package ru.bmstu.rip.carrental.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.bmstu.rip.carrental.dto.request.CarRequest;
import ru.bmstu.rip.carrental.dto.request.StatusRequest;
import ru.bmstu.rip.carrental.dto.response.BookedPeriod;
import ru.bmstu.rip.carrental.dto.response.CarResponse;
import ru.bmstu.rip.carrental.dto.response.CarStatusResponse;
import ru.bmstu.rip.carrental.service.CarService;
import ru.bmstu.rip.carrental.stream.CalendarStream;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/cars")
public class CarController {
    private final CarService service;
    private final CalendarStream calendar;

    public CarController(CarService service, CalendarStream calendar) {
        this.service = service;
        this.calendar = calendar;
    }

    @PostMapping
    public ResponseEntity<CarResponse> create(@Valid @RequestBody CarRequest request) {
        CarResponse car = service.create(request);
        return ResponseEntity.created(URI.create("/api/cars/" + car.id())).body(car);
    }

    @GetMapping
    public List<CarResponse> findAll(
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) String carClass,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate) {
        return service.findAll(brand, carClass, startDate, endDate);
    }

    @GetMapping("/{id}")
    public CarResponse get(@PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    public CarResponse update(@PathVariable long id, @Valid @RequestBody CarRequest request) {
        return service.update(id, request);
    }

    @GetMapping("/{id}/calendar")
    public Mono<List<BookedPeriod>> getCalendar(@PathVariable long id) {
        return calendar.snapshot(id);
    }

    @GetMapping(value = "/{id}/calendar/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<List<BookedPeriod>>> watchCalendar(@PathVariable long id) {
        return calendar.watch(id);
    }

    @GetMapping("/{id}/status")
    public CarStatusResponse getStatus(
            @PathVariable long id,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate) {
        return service.getStatus(id, startDate, endDate);
    }

    @PatchMapping("/{id}/status")
    public CarStatusResponse changeStatus(@PathVariable long id, @Valid @RequestBody StatusRequest request) {
        return service.changeStatus(id, request.status());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        service.delete(id);
    }
}

package ru.bmstu.rip.carrental.controller;

import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.dto.response.CustomerResponse;
import ru.bmstu.rip.carrental.dto.response.RentalResponse;
import ru.bmstu.rip.carrental.dto.response.RentalStatusResponse;
import ru.bmstu.rip.carrental.service.RentalService;
import ru.bmstu.rip.carrental.stream.RentalStream;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api")
public class RentalController {
    private final RentalService service;
    private final RentalStream stream;

    public RentalController(RentalService service, RentalStream stream) {
        this.service = service;
        this.stream = stream;
    }

    @PostMapping("/customers")
    public ResponseEntity<CustomerResponse> createCustomer(@Valid @RequestBody CustomerRequest request) {
        CustomerResponse customer = service.createCustomer(request);
        return ResponseEntity.created(URI.create("/api/customers/" + customer.id())).body(customer);
    }

    @GetMapping("/customers/{id}")
    public CustomerResponse getCustomer(@PathVariable long id) {
        return service.getCustomer(id);
    }

    @GetMapping("/customers/{id}/rentals")
    public List<RentalResponse> findByCustomer(@PathVariable long id) {
        return service.findByCustomer(id);
    }

    @PostMapping("/rentals")
    public ResponseEntity<RentalResponse> create(@Valid @RequestBody RentalRequest request) {
        RentalResponse rental = service.create(request);
        return ResponseEntity.created(URI.create("/api/rentals/" + rental.id())).body(rental);
    }

    @GetMapping("/rentals/{id}")
    public RentalResponse get(@PathVariable long id) {
        return service.get(id);
    }

    @GetMapping("/rentals/{id}/status")
    public Mono<RentalStatusResponse> getStatus(@PathVariable long id) {
        return stream.snapshot(id);
    }

    @GetMapping(value = "/rentals/{id}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<RentalStatusResponse>> watch(@PathVariable long id) {
        return stream.watch(id);
    }

    @PatchMapping("/rentals/{id}/cancel")
    public RentalResponse cancel(@PathVariable long id) {
        return service.cancel(id);
    }

    @PatchMapping("/rentals/{id}/return")
    public RentalResponse returnCar(@PathVariable long id) {
        return service.returnCar(id);
    }
}

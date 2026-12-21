package ru.bmstu.rip.carrental.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.bmstu.rip.carrental.cache.RedisCache;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.dto.response.CustomerResponse;
import ru.bmstu.rip.carrental.dto.response.RentalResponse;
import ru.bmstu.rip.carrental.dto.response.RentalStatusResponse;
import ru.bmstu.rip.carrental.entity.Car;
import ru.bmstu.rip.carrental.entity.Customer;
import ru.bmstu.rip.carrental.entity.Rental;
import ru.bmstu.rip.carrental.event.RentalChanged;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.exception.ResourceNotFoundException;
import ru.bmstu.rip.carrental.repository.CustomerRepository;
import ru.bmstu.rip.carrental.repository.RentalOutbox;
import ru.bmstu.rip.carrental.repository.RentalRepository;
import tools.jackson.core.type.TypeReference;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class RentalService {
    private final RentalRepository rentals;
    private final CustomerRepository customers;
    private final CarService carService;
    private final Clock clock;
    private final RedisCache cache;
    private final RentalOutbox outbox;
    private final ApplicationEventPublisher events;
    @Value("${cache.rental-ttl}")
    private Duration rentalTtl;
    @Value("${cache.history-ttl}")
    private Duration historyTtl;

    public RentalService(RentalRepository rentals, CustomerRepository customers, CarService carService,
                         Clock clock, RedisCache cache, RentalOutbox outbox, ApplicationEventPublisher events) {
        this.rentals = rentals;
        this.customers = customers;
        this.carService = carService;
        this.clock = clock;
        this.cache = cache;
        this.outbox = outbox;
        this.events = events;
    }

    @Transactional
    public CustomerResponse createCustomer(CustomerRequest request) {
        if (customers.existsByEmailOrDriverLicenseNumber(request.email(), request.driverLicenseNumber())) {
            throw new ConflictException("Клиент с таким email или водительским удостоверением уже зарегистрирован");
        }
        Customer customer = new Customer(request.name().strip(), request.email(), request.driverLicenseNumber());
        return CustomerResponse.from(customers.save(customer));
    }

    public CustomerResponse getCustomer(long id) {
        return CustomerResponse.from(requireCustomer(id));
    }

    @Transactional
    public RentalResponse create(RentalRequest request) {
        Customer customer = requireCustomer(request.customerId());
        Car car = carService.lockAvailableCar(request.carId(), request.startDate(), request.endDate());
        Rental rental = new Rental(customer, car, request.startDate(), request.endDate());
        return afterChange(rentals.save(rental));
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public RentalResponse get(long id) {
        checkRentalId(id);
        return cache.get(rentalKey(id), rentalTtl, new TypeReference<>() {}, () -> RentalResponse.from(requireRental(id)));
    }

    public RentalStatusResponse getStatus(long id) {
        checkRentalId(id);
        return RentalStatusResponse.from(requireRental(id), LocalDate.now(clock));
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<RentalResponse> findByCustomer(long customerId) {
        checkCustomerId(customerId);
        return cache.get(historyKey(customerId), historyTtl, new TypeReference<>() {}, () -> {
            requireCustomer(customerId);
            return rentals.findByCustomerIdOrderById(customerId).stream().map(RentalResponse::from).toList();
        });
    }

    @Transactional
    public RentalResponse cancel(long id) {
        Rental rental = lockRental(id);
        rental.cancel(LocalDate.now(clock));
        return afterChange(rental);
    }

    @Transactional
    public RentalResponse returnCar(long id) {
        Rental rental = lockRental(id);
        rental.returnCar(LocalDate.now(clock));
        return afterChange(rental);
    }

    private RentalResponse afterChange(Rental rental) {
        outbox.add(rental);
        cache.evictAfterCommit(rentalKey(rental.getId()), historyKey(rental.getCustomer().getId()));
        events.publishEvent(new RentalChanged(rental.getId()));
        return RentalResponse.from(rental);
    }

    private String rentalKey(long id) {
        return "rip6:rental:" + id;
    }

    private String historyKey(long customerId) {
        return "rip6:customer:" + customerId + ":rentals";
    }

    private void checkCustomerId(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Идентификатор клиента должен быть положительным");
        }
    }

    private Customer requireCustomer(long id) {
        checkCustomerId(id);
        return customers.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Клиент с id " + id + " не найден"));
    }

    private Rental requireRental(long id) {
        return rentals.findById(id).orElseThrow(() -> missingRental(id));
    }

    private Rental lockRental(long id) {
        checkRentalId(id);
        return rentals.findForUpdate(id).orElseThrow(() -> missingRental(id));
    }

    private void checkRentalId(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Идентификатор аренды должен быть положительным");
        }
    }

    private ResourceNotFoundException missingRental(long id) {
        return new ResourceNotFoundException("Аренда с id " + id + " не найдена");
    }
}

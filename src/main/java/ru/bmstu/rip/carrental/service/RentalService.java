package ru.bmstu.rip.carrental.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.dto.response.CustomerResponse;
import ru.bmstu.rip.carrental.dto.response.RentalResponse;
import ru.bmstu.rip.carrental.entity.Car;
import ru.bmstu.rip.carrental.entity.Customer;
import ru.bmstu.rip.carrental.entity.Rental;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.exception.ResourceNotFoundException;
import ru.bmstu.rip.carrental.repository.CustomerRepository;
import ru.bmstu.rip.carrental.repository.RentalRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class RentalService {
    private final RentalRepository rentals;
    private final CustomerRepository customers;
    private final CarService carService;
    private final Clock clock;

    public RentalService(RentalRepository rentals, CustomerRepository customers, CarService carService, Clock clock) {
        this.rentals = rentals;
        this.customers = customers;
        this.carService = carService;
        this.clock = clock;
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
        return RentalResponse.from(rentals.save(rental));
    }

    public RentalResponse get(long id) {
        checkRentalId(id);
        Rental rental = rentals.findById(id).orElseThrow(() -> missingRental(id));
        return RentalResponse.from(rental);
    }

    public List<RentalResponse> findByCustomer(long customerId) {
        requireCustomer(customerId);
        return rentals.findByCustomerIdOrderById(customerId).stream().map(RentalResponse::from).toList();
    }

    @Transactional
    public RentalResponse cancel(long id) {
        Rental rental = lockRental(id);
        rental.cancel(LocalDate.now(clock));
        return RentalResponse.from(rental);
    }

    @Transactional
    public RentalResponse returnCar(long id) {
        Rental rental = lockRental(id);
        rental.returnCar(LocalDate.now(clock));
        return RentalResponse.from(rental);
    }

    private Customer requireCustomer(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Идентификатор клиента должен быть положительным");
        }
        return customers.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Клиент с id " + id + " не найден"));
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

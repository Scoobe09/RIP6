package ru.bmstu.rip.carrental.service;

import org.springframework.stereotype.Service;
import ru.bmstu.rip.carrental.dto.request.CustomerRequest;
import ru.bmstu.rip.carrental.dto.request.RentalRequest;
import ru.bmstu.rip.carrental.dto.response.CustomerResponse;
import ru.bmstu.rip.carrental.dto.response.RentalResponse;
import ru.bmstu.rip.carrental.entity.Customer;
import ru.bmstu.rip.carrental.entity.Rental;
import ru.bmstu.rip.carrental.exception.ConflictException;
import ru.bmstu.rip.carrental.exception.ResourceNotFoundException;
import ru.bmstu.rip.carrental.repository.RentalRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static ru.bmstu.rip.carrental.entity.Rental.Status.BOOKED;
import static ru.bmstu.rip.carrental.entity.Rental.Status.CANCELLED;
import static ru.bmstu.rip.carrental.entity.Rental.Status.RETURNED;

@Service
public class RentalService {
    private final RentalRepository repository;
    private final CarService carService;
    private final Clock clock;

    public RentalService(RentalRepository repository, CarService carService, Clock clock) {
        this.repository = repository;
        this.carService = carService;
        this.clock = clock;
    }

    public synchronized CustomerResponse createCustomer(CustomerRequest request) {
        if (repository.existsByEmailOrLicense(request.email(), request.driverLicenseNumber())) {
            throw new ConflictException("Клиент с таким email или водительским удостоверением уже зарегистрирован");
        }
        Customer customer = new Customer(repository.nextCustomerId(), request.name().strip(),
                request.email(), request.driverLicenseNumber());
        repository.saveCustomer(customer);
        return CustomerResponse.from(customer);
    }

    public synchronized CustomerResponse getCustomer(long id) {
        return CustomerResponse.from(requireCustomer(id));
    }

    public synchronized RentalResponse create(RentalRequest request) {
        requireCustomer(request.customerId());
        BigDecimal rate = carService.reserve(request.carId(), request.startDate(), request.endDate());
        try {
            long days = ChronoUnit.DAYS.between(request.startDate(), request.endDate());
            Rental rental = new Rental(repository.nextRentalId(), request.customerId(), request.carId(),
                    request.startDate(), request.endDate(), BOOKED, rate.multiply(BigDecimal.valueOf(days)));
            repository.saveRental(rental);
            return RentalResponse.from(rental);
        } catch (RuntimeException ex) {
            carService.release(request.carId(), request.startDate(), request.endDate());
            throw ex;
        }
    }

    public synchronized RentalResponse get(long id) {
        return RentalResponse.from(requireRental(id));
    }

    public synchronized List<RentalResponse> findByCustomer(long customerId) {
        requireCustomer(customerId);
        return repository.findByCustomerId(customerId).stream().map(RentalResponse::from).toList();
    }

    public synchronized RentalResponse cancel(long id) {
        Rental rental = requireOpenRental(id);
        if (LocalDate.now(clock).isAfter(rental.startDate())) {
            throw new ConflictException("После дня выдачи вместо отмены нужно оформить возврат");
        }
        return close(rental, CANCELLED);
    }

    public synchronized RentalResponse returnCar(long id) {
        Rental rental = requireOpenRental(id);
        if (LocalDate.now(clock).isBefore(rental.startDate())) {
            throw new ConflictException("До начала аренды можно только отменить бронь");
        }
        return close(rental, RETURNED);
    }

    private RentalResponse close(Rental rental, Rental.Status status) {
        // После даты окончания период уже свободен, а машину могли удалить из парка.
        if (LocalDate.now(clock).isBefore(rental.endDate())) {
            carService.release(rental.carId(), rental.startDate(), rental.endDate());
        }
        Rental closed = rental.withStatus(status);
        repository.saveRental(closed);
        return RentalResponse.from(closed);
    }

    private Customer requireCustomer(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Идентификатор клиента должен быть положительным");
        }
        return repository.findCustomer(id)
                .orElseThrow(() -> new ResourceNotFoundException("Клиент с id " + id + " не найден"));
    }

    private Rental requireRental(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Идентификатор аренды должен быть положительным");
        }
        return repository.findRental(id)
                .orElseThrow(() -> new ResourceNotFoundException("Аренда с id " + id + " не найдена"));
    }

    private Rental requireOpenRental(long id) {
        Rental rental = requireRental(id);
        if (rental.status() != BOOKED) {
            throw new ConflictException("Бронь уже отменена или автомобиль возвращён");
        }
        return rental;
    }
}

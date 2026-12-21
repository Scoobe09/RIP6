package ru.bmstu.rip.carrental.repository;

import org.springframework.stereotype.Repository;
import ru.bmstu.rip.carrental.entity.Customer;
import ru.bmstu.rip.carrental.entity.Rental;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class InMemoryRentalRepository implements RentalRepository {
    private final Map<Long, Customer> customers = new HashMap<>();
    private final Map<Long, Rental> rentals = new LinkedHashMap<>();
    private long lastCustomerId;
    private long lastRentalId;

    @Override
    public long nextCustomerId() {
        return ++lastCustomerId;
    }

    @Override
    public void saveCustomer(Customer customer) {
        customers.put(customer.id(), customer);
    }

    @Override
    public Optional<Customer> findCustomer(long id) {
        return Optional.ofNullable(customers.get(id));
    }

    @Override
    public boolean existsByEmailOrLicense(String email, String driverLicenseNumber) {
        return customers.values().stream().anyMatch(customer ->
                customer.email().equals(email) || customer.driverLicenseNumber().equals(driverLicenseNumber));
    }

    @Override
    public long nextRentalId() {
        return ++lastRentalId;
    }

    @Override
    public void saveRental(Rental rental) {
        rentals.put(rental.id(), rental);
    }

    @Override
    public Optional<Rental> findRental(long id) {
        return Optional.ofNullable(rentals.get(id));
    }

    @Override
    public List<Rental> findByCustomerId(long customerId) {
        return rentals.values().stream()
                .filter(rental -> rental.customerId() == customerId)
                .toList();
    }
}

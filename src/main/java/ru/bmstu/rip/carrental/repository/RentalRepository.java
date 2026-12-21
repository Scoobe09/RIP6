package ru.bmstu.rip.carrental.repository;

import ru.bmstu.rip.carrental.entity.Customer;
import ru.bmstu.rip.carrental.entity.Rental;

import java.util.List;
import java.util.Optional;

public interface RentalRepository {
    long nextCustomerId();
    void saveCustomer(Customer customer);
    Optional<Customer> findCustomer(long id);
    boolean existsByEmailOrLicense(String email, String driverLicenseNumber);

    long nextRentalId();
    void saveRental(Rental rental);
    Optional<Rental> findRental(long id);
    List<Rental> findByCustomerId(long customerId);
}

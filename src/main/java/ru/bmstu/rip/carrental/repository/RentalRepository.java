package ru.bmstu.rip.carrental.repository;

import ru.bmstu.rip.carrental.entity.Customer;
import ru.bmstu.rip.carrental.entity.Rental;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface RentalRepository {
    long nextCustomerId();
    void saveCustomer(Customer customer);
    Optional<Customer> findCustomer(long id);
    boolean existsByEmailOrLicense(String email, String driverLicenseNumber);

    long nextRentalId();
    void saveRental(Rental rental);
    Optional<Rental> findRental(long id);
    List<Rental> findByCustomerId(long customerId);
    Set<Long> findBusyCarIds(LocalDate startDate, LocalDate endDate);
    boolean hasOverlappingBooking(long carId, LocalDate startDate, LocalDate endDate);
    boolean hasBookingAfter(long carId, LocalDate today);
}

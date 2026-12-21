package ru.bmstu.rip.carrental.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.bmstu.rip.carrental.entity.Customer;

public interface CustomerRepository extends JpaRepository<Customer, Long> {
    boolean existsByEmailOrDriverLicenseNumber(String email, String driverLicenseNumber);
}

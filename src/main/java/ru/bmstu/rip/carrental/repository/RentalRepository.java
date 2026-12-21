package ru.bmstu.rip.carrental.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import ru.bmstu.rip.carrental.entity.Rental;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RentalRepository extends JpaRepository<Rental, Long> {
    List<Rental> findByCustomerIdOrderById(long customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Rental r where r.id = :id")
    Optional<Rental> findForUpdate(long id);

    @Query("""
            select count(r) > 0 from Rental r
            where r.car.id = :carId and r.status = BOOKED
              and r.startDate < :endDate and r.endDate > :startDate
            """)
    boolean hasOverlappingBooking(long carId, LocalDate startDate, LocalDate endDate);

    @Query("""
            select count(r) > 0 from Rental r
            where r.car.id = :carId and r.status = BOOKED and r.endDate > :today
            """)
    boolean hasBookingAfter(long carId, LocalDate today);
}

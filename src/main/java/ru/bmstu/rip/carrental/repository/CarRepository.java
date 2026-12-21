package ru.bmstu.rip.carrental.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import ru.bmstu.rip.carrental.entity.Car;
import ru.bmstu.rip.carrental.entity.CarStatus;

import java.util.List;
import java.util.Optional;

public interface CarRepository extends JpaRepository<Car, Long> {
    Optional<Car> findByIdAndArchivedFalse(long id);

    Optional<Car> findByRegistrationNumberAndArchivedFalse(String registrationNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Car c where c.id = :id and c.archived = false")
    Optional<Car> findForUpdate(long id);

    @Query("""
            select c from CarStatus s join s.car c
            where c.archived = false
              and (:brand is null or lower(c.brand) = :brand)
              and (:carClass is null or lower(c.carClass) = :carClass)
              and (:state is null or s.status = :state)
            order by c.id
            """)
    List<Car> search(String brand, String carClass, CarStatus.State state);
}

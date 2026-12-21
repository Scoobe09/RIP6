package ru.bmstu.rip.carrental.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.bmstu.rip.carrental.entity.CarStatus;

public interface CarStatusRepository extends JpaRepository<CarStatus, Long> {
}

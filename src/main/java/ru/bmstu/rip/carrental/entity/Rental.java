package ru.bmstu.rip.carrental.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import ru.bmstu.rip.carrental.exception.ConflictException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "rentals")
public class Rental {
    public enum Status {
        BOOKED, CANCELLED, RETURNED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "car_id")
    private Car car;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column(nullable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal totalCost;

    protected Rental() {
    }

    public Rental(Customer customer, Car car, LocalDate startDate, LocalDate endDate) {
        this.customer = customer;
        this.car = car;
        this.startDate = startDate;
        this.endDate = endDate;
        this.status = Status.BOOKED;
        long days = ChronoUnit.DAYS.between(startDate, endDate);
        this.totalCost = car.getDailyRate().multiply(BigDecimal.valueOf(days));
    }

    public boolean canCancel(LocalDate today) {
        return status == Status.BOOKED && !today.isAfter(startDate);
    }

    public boolean canReturn(LocalDate today) {
        return status == Status.BOOKED && !today.isBefore(startDate);
    }

    public void cancel(LocalDate today) {
        checkOpen();
        if (!canCancel(today)) {
            throw new ConflictException("После дня выдачи вместо отмены нужно оформить возврат");
        }
        status = Status.CANCELLED;
    }

    public void returnCar(LocalDate today) {
        checkOpen();
        if (!canReturn(today)) {
            throw new ConflictException("До начала аренды можно только отменить бронь");
        }
        status = Status.RETURNED;
    }

    private void checkOpen() {
        if (status != Status.BOOKED) {
            throw new ConflictException("Бронь уже отменена или автомобиль возвращён");
        }
    }

    public Long getId() {
        return id;
    }

    public Customer getCustomer() {
        return customer;
    }

    public Car getCar() {
        return car;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public Status getStatus() {
        return status;
    }

    public BigDecimal getTotalCost() {
        return totalCost;
    }
}

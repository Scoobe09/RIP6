package ru.bmstu.rip.carrental.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "car_statuses")
public class CarStatus {
    public enum State {
        AVAILABLE, MAINTENANCE
    }

    @Id
    private Long carId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "car_id")
    private Car car;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private State status;

    @Column(nullable = false)
    private Instant changedAt;

    protected CarStatus() {
    }

    public CarStatus(Car car, Instant now) {
        this.car = car;
        this.status = State.AVAILABLE;
        this.changedAt = now;
    }

    public void changeTo(State newStatus, Instant now) {
        if (status != newStatus) {
            status = newStatus;
            changedAt = now;
        }
    }

    public State getStatus() {
        return status;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}

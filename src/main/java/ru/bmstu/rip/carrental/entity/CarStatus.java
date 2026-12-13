package ru.bmstu.rip.carrental.entity;

import java.time.Instant;

public record CarStatus(long carId, State status, Instant changedAt) {
    public enum State {
        AVAILABLE, MAINTENANCE
    }
}

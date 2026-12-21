package ru.bmstu.rip.carrental.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.bmstu.rip.carrental.entity.Rental;
import ru.bmstu.rip.carrental.event.RentalEvent;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class RentalOutbox {
    private final JdbcTemplate jdbc;

    public RentalOutbox(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void add(Rental rental) {
        RentalEvent.Type type = switch (rental.getStatus()) {
            case BOOKED -> RentalEvent.Type.CarRented;
            case RETURNED -> RentalEvent.Type.CarReturned;
            case CANCELLED -> RentalEvent.Type.RentalCancelled;
        };
        jdbc.update("""
                INSERT INTO rental_outbox(event_type, rental_id, car_id, start_date, end_date)
                VALUES (?, ?, ?, ?, ?)
                """, type.name(), rental.getId(), rental.getCar().getId(), rental.getStartDate(), rental.getEndDate());
    }

    public List<RentalEvent> lockBatch() {
        // У одной аренды сначала отправляем бронь и только потом её отмену или возврат.
        return jdbc.query("""
                SELECT event_id, event_type, rental_id, car_id, start_date, end_date
                FROM rental_outbox o
                WHERE NOT EXISTS (
                    SELECT 1 FROM rental_outbox prev
                    WHERE prev.rental_id = o.rental_id AND prev.id < o.id
                )
                ORDER BY o.id
                LIMIT 25 FOR UPDATE SKIP LOCKED
                """, (rs, row) -> new RentalEvent(
                rs.getObject("event_id", UUID.class), RentalEvent.Type.valueOf(rs.getString("event_type")),
                rs.getLong("rental_id"), rs.getLong("car_id"), rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class)));
    }

    public void remove(UUID eventId) {
        jdbc.update("DELETE FROM rental_outbox WHERE event_id = ?", eventId);
    }
}

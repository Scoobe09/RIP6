package ru.bmstu.rip.carrental.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import ru.bmstu.rip.carrental.dto.response.BookedPeriod;
import ru.bmstu.rip.carrental.event.RentalEvent;

import java.time.LocalDate;
import java.util.List;

@Repository
public class CarCalendarRepository {
    private final JdbcTemplate jdbc;

    public CarCalendarRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean record(RentalEvent event) {
        return jdbc.update("""
                INSERT INTO car_rental_events(event_id, event_type, rental_id, car_id, start_date, end_date)
                SELECT ?, ?, ?, id, ?, ? FROM cars WHERE id = ?
                ON CONFLICT DO NOTHING
                """, event.eventId(), event.type().name(), event.rentalId(),
                event.startDate(), event.endDate(), event.carId()) == 1;
    }

    public List<BookedPeriod> findActive(long carId, LocalDate today) {
        // Возврат или отмена закрывают бронь независимо от порядка доставки событий.
        return jdbc.query("""
                SELECT b.rental_id, b.start_date, b.end_date
                FROM car_rental_events b
                WHERE b.car_id = ? AND b.event_type = 'CarRented' AND b.end_date > ?
                  AND NOT EXISTS (
                      SELECT 1 FROM car_rental_events e
                      WHERE e.rental_id = b.rental_id AND e.car_id = b.car_id
                        AND e.event_type IN ('CarReturned', 'RentalCancelled')
                  )
                ORDER BY b.start_date, b.rental_id
                """, (rs, row) -> new BookedPeriod(rs.getLong("rental_id"),
                rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class)),
                carId, today);
    }
}

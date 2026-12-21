CREATE TABLE rental_outbox (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id UUID NOT NULL DEFAULT gen_random_uuid() UNIQUE,
    event_type VARCHAR(24) NOT NULL CHECK (event_type IN ('CarRented', 'CarReturned', 'RentalCancelled')),
    rental_id BIGINT NOT NULL REFERENCES rentals(id),
    car_id BIGINT NOT NULL REFERENCES cars(id),
    start_date DATE NOT NULL,
    end_date DATE NOT NULL CHECK (end_date > start_date),
    UNIQUE (rental_id, event_type)
);

-- При обновлении приложения в базе уже могут быть действующие брони.
INSERT INTO rental_outbox(event_type, rental_id, car_id, start_date, end_date)
SELECT 'CarRented', id, car_id, start_date, end_date
FROM rentals
WHERE status = 'BOOKED' AND end_date > CURRENT_DATE;

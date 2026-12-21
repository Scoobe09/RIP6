CREATE TABLE car_rental_events (
    event_id UUID PRIMARY KEY,
    event_type VARCHAR(24) NOT NULL CHECK (event_type IN ('CarRented', 'CarReturned', 'RentalCancelled')),
    rental_id BIGINT NOT NULL,
    car_id BIGINT NOT NULL REFERENCES cars(id),
    start_date DATE NOT NULL,
    end_date DATE NOT NULL CHECK (end_date > start_date),
    UNIQUE (rental_id, event_type)
);

CREATE INDEX idx_car_rental_dates ON car_rental_events (car_id, start_date)
    WHERE event_type = 'CarRented';

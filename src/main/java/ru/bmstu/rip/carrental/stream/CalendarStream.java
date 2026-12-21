package ru.bmstu.rip.carrental.stream;

import org.springframework.context.event.EventListener;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.bmstu.rip.carrental.dto.response.BookedPeriod;
import ru.bmstu.rip.carrental.event.RentalEvent;
import ru.bmstu.rip.carrental.exception.CarNotFoundException;
import ru.bmstu.rip.carrental.service.CarService;

import java.util.List;

@Service
public class CalendarStream {
    private final CarService cars;
    private final LiveUpdates updates;

    public CalendarStream(CarService cars, LiveUpdates updates) {
        this.cars = cars;
        this.updates = updates;
    }

    @EventListener
    public void onCalendarChange(RentalEvent event) {
        updates.signal(channel(event.carId()));
    }

    public Mono<List<BookedPeriod>> snapshot(long carId) {
        return LiveUpdates.snapshot(() -> cars.getCalendar(carId));
    }

    public Flux<ServerSentEvent<List<BookedPeriod>>> watch(long carId) {
        // Если машину удалили при открытом соединении, завершаем уже начатый поток.
        return updates.watch(channel(carId), "calendar", snapshot(carId))
                .switchOnFirst((first, stream) ->
                        first.hasValue() ? stream.onErrorComplete(CarNotFoundException.class) : stream);
    }

    private String channel(long carId) {
        return "rip6:watch:calendar:" + carId;
    }
}

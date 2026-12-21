package ru.bmstu.rip.carrental.stream;

import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.bmstu.rip.carrental.dto.response.RentalStatusResponse;
import ru.bmstu.rip.carrental.entity.Rental;
import ru.bmstu.rip.carrental.event.RentalChanged;
import ru.bmstu.rip.carrental.service.RentalService;

@Service
public class RentalStream {
    private final RentalService rentals;
    private final LiveUpdates updates;

    public RentalStream(RentalService rentals, LiveUpdates updates) {
        this.rentals = rentals;
        this.updates = updates;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onChange(RentalChanged event) {
        updates.signal(channel(event.rentalId()));
    }

    public Mono<RentalStatusResponse> snapshot(long rentalId) {
        return LiveUpdates.snapshot(() -> rentals.getStatus(rentalId));
    }

    public Flux<ServerSentEvent<RentalStatusResponse>> watch(long rentalId) {
        return updates.watch(channel(rentalId), "rental", snapshot(rentalId))
                .takeUntil(event -> event.data() != null && event.data().status() != Rental.Status.BOOKED);
    }

    private String channel(long rentalId) {
        return "rip6:watch:rental:" + rentalId;
    }
}

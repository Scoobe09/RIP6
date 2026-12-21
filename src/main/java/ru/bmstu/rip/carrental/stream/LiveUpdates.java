package ru.bmstu.rip.carrental.stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.function.Supplier;

@Component
public class LiveUpdates {
    private static final Logger log = LoggerFactory.getLogger(LiveUpdates.class);

    private final StringRedisTemplate redis;
    private final ReactiveStringRedisTemplate receiver;
    private final Duration refresh;

    public LiveUpdates(StringRedisTemplate redis, ReactiveStringRedisTemplate receiver,
                       @Value("${stream.refresh-interval}") Duration refresh) {
        this.redis = redis;
        this.receiver = receiver;
        this.refresh = refresh;
    }

    public void signal(String channel) {
        try {
            redis.convertAndSend(channel, "changed");
        } catch (DataAccessException ex) {
            log.warn("Не удалось отправить уведомление в канал {}", channel);
        }
    }

    public static <T> Mono<T> snapshot(Supplier<T> read) {
        // JPA и JDBC блокируют поток. Читаем данные заново при каждой подписке на Mono.
        return Mono.fromCallable(read::get).subscribeOn(Schedulers.boundedElastic());
    }

    public <T> Flux<ServerSentEvent<T>> watch(String channel, String eventName, Mono<T> snapshot) {
        Flux<ServerSentEvent<T>> changes = triggers(channel)
                .onBackpressureLatest()
                .concatMap(ignored -> snapshot, 0)
                .distinctUntilChanged()
                .map(value -> ServerSentEvent.builder(value).event(eventName).build());

        Flux<ServerSentEvent<T>> heartbeat = Flux.interval(refresh)
                .onBackpressureDrop()
                .map(tick -> ServerSentEvent.<T>builder().comment("keep-alive").build());
        return changes.mergeWith(heartbeat);
    }

    private Flux<Long> triggers(String channel) {
        // Сначала подписываемся на канал, затем читаем начальное состояние.
        return Mono.defer(() -> receiver.listenToChannelLater(channel))
                .timeout(Duration.ofSeconds(2))
                .flatMapMany(messages -> messages.map(message -> 0L)
                        .mergeWith(Flux.interval(refresh))
                        .startWith(0L))
                .onErrorResume(ex -> {
                    log.warn("Канал {} недоступен, включена периодическая проверка", channel);
                    return Flux.interval(Duration.ZERO, refresh);
                });
    }
}

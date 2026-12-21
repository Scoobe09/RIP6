package ru.bmstu.rip.carrental.event;

import org.apache.kafka.common.KafkaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.bmstu.rip.carrental.repository.RentalOutbox;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
public class RentalEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(RentalEventPublisher.class);

    private final RentalOutbox outbox;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final String topic;

    public RentalEventPublisher(RentalOutbox outbox, KafkaTemplate<String, String> kafka,
                                ObjectMapper mapper, @Value("${rental.events.topic}") String topic) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.mapper = mapper;
        this.topic = topic;
    }

    @Scheduled(cron = "${rental.events.publish-cron}")
    @Transactional
    public void publish() {
        for (RentalEvent event : outbox.lockBatch()) {
            String key = Long.toString(event.carId());
            String json = mapper.writeValueAsString(event);
            try {
                kafka.send(topic, key, json).get(12, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException | TimeoutException | KafkaException | org.springframework.kafka.KafkaException ex) {
                log.warn("Событие {} осталось в очереди до следующей попытки: {}", event.eventId(), ex.getMessage());
                return;
            }
            outbox.remove(event.eventId());
        }
    }
}

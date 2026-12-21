package ru.bmstu.rip.carrental.event;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import ru.bmstu.rip.carrental.repository.CarCalendarRepository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class RentalEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(RentalEventConsumer.class);

    private final ObjectMapper mapper;
    private final CarCalendarRepository calendar;
    private final ApplicationEventPublisher events;

    public RentalEventConsumer(ObjectMapper mapper, CarCalendarRepository calendar, ApplicationEventPublisher events) {
        this.mapper = mapper;
        this.calendar = calendar;
        this.events = events;
    }

    @KafkaListener(topics = "${rental.events.topic}")
    public void receive(ConsumerRecord<String, String> message) {
        if (message.value() == null) {
            return;
        }
        RentalEvent event;
        try {
            event = mapper.readValue(message.value(), RentalEvent.class);
        } catch (JacksonException ex) {
            log.warn("Некорректное событие аренды в разделе {}, смещение {}", message.partition(), message.offset());
            return;
        }
        if (event == null || !Long.toString(event.carId()).equals(message.key())) {
            log.warn("Ключ сообщения не соответствует идентификатору автомобиля");
            return;
        }
        if (calendar.record(event)) {
            events.publishEvent(event);
        }
    }
}

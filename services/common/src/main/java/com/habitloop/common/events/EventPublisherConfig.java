package com.habitloop.common.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.common.HabitLoopProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;

@Configuration
public class EventPublisherConfig {

    @Bean
    @ConditionalOnMissingBean
    public EventPublisher eventPublisher(HabitLoopProperties props, ObjectProvider<EventBridgeClient> client,
                                         ObjectMapper mapper, MeterRegistry registry) {
        if (!props.getEvents().isEnabled()) {
            return new LoggingEventPublisher();
        }
        return new EventBridgeEventPublisher(client.getObject(), mapper, props.getEvents().getBusName(),
                props.getEvents().getSource(), registry);
    }
}

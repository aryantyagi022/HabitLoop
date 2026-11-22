package com.habitloop.integration.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.common.events.SqsEventConsumer;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.sqs.SqsClient;

@Configuration
@ConditionalOnExpression("!'${habitloop.status.queue-url:}'.isBlank()")
public class StatusConsumerConfig {
    @Bean
    SqsEventConsumer integrationStatusConsumer(SqsClient sqs, ObjectMapper mapper, MeterRegistry registry,
                                               @Value("${habitloop.status.queue-url}") String queueUrl,
                                               StatusEventHandler handler) {
        return new SqsEventConsumer(sqs, mapper, queueUrl, "integration-status", registry, handler::handle);
    }
}

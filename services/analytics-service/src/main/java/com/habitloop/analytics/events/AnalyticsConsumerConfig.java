package com.habitloop.analytics.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.common.events.SqsEventConsumer;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.sqs.SqsClient;

@Configuration
@ConditionalOnExpression("!'${habitloop.analytics.queue-url:}'.isBlank()")
public class AnalyticsConsumerConfig {
    @Bean
    SqsEventConsumer analyticsConsumer(SqsClient sqs, ObjectMapper mapper, MeterRegistry registry,
                                       @Value("${habitloop.analytics.queue-url}") String queueUrl,
                                       AnalyticsEventHandler handler) {
        return new SqsEventConsumer(sqs, mapper, queueUrl, "analytics", registry, handler::handle);
    }
}

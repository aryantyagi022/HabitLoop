package com.habitloop.activity.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.common.events.SqsEventConsumer;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.sqs.SqsClient;

/** Starts the SQS poller only when a queue URL is configured (docker-compose / ECS), not in unit tests. */
@Configuration
@ConditionalOnExpression("!'${habitloop.ingest.queue-url:}'.isBlank()")
public class IngestConsumerConfig {
    @Bean
    SqsEventConsumer activityIngestConsumer(SqsClient sqs, ObjectMapper mapper, MeterRegistry registry,
                                            @Value("${habitloop.ingest.queue-url}") String queueUrl,
                                            PartnerIngestHandler handler) {
        return new SqsEventConsumer(sqs, mapper, queueUrl, "activity-ingest", registry, handler::handle);
    }
}

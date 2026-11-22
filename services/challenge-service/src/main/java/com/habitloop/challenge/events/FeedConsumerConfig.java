package com.habitloop.challenge.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.common.events.SqsEventConsumer;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.sqs.SqsClient;

@Configuration
@ConditionalOnExpression("!'${habitloop.feed.queue-url:}'.isBlank()")
public class FeedConsumerConfig {
    @Bean
    SqsEventConsumer challengeFeedConsumer(SqsClient sqs, ObjectMapper mapper, MeterRegistry registry,
                                           @Value("${habitloop.feed.queue-url}") String queueUrl,
                                           ActivityFeedHandler handler) {
        return new SqsEventConsumer(sqs, mapper, queueUrl, "challenge-feed", registry, handler::handle);
    }
}

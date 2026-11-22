package com.habitloop.common.aws;

import com.habitloop.common.HabitLoopProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.net.URI;

/**
 * AWS SDK clients use the default credentials chain: env vars locally (LocalStack dummy creds),
 * the ECS task IAM role in AWS. No access keys are ever stored in code or images.
 */
@Configuration
public class AwsClientConfig {

    public static <B extends AwsClientBuilder<B, C>, C> C build(B builder, HabitLoopProperties props) {
        builder.region(Region.of(props.getAws().getRegion()));
        String endpoint = props.getAws().getEndpoint();
        if (endpoint != null && !endpoint.isBlank()) {
            builder.endpointOverride(URI.create(endpoint));
        }
        return builder.build();
    }

    @Bean
    @ConditionalOnMissingBean
    public EventBridgeClient eventBridgeClient(HabitLoopProperties props) {
        return build(EventBridgeClient.builder(), props);
    }

    @Bean
    @ConditionalOnMissingBean
    public SqsClient sqsClient(HabitLoopProperties props) {
        return build(SqsClient.builder(), props);
    }
}

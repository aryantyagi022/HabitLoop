package com.habitloop.common;

import com.habitloop.common.aws.AwsClientConfig;
import com.habitloop.common.error.GlobalExceptionHandler;
import com.habitloop.common.events.EventPublisherConfig;
import com.habitloop.common.security.JwtService;
import com.habitloop.common.security.SecurityConfig;
import com.habitloop.common.web.CorrelationIdFilter;
import com.habitloop.common.web.OpenApiConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;

/** Wires shared infrastructure into every service that depends on the common module. */
@AutoConfiguration
@EnableConfigurationProperties(HabitLoopProperties.class)
@Import({JwtService.class, SecurityConfig.class, GlobalExceptionHandler.class, AwsClientConfig.class,
        EventPublisherConfig.class, CorrelationIdFilter.class, OpenApiConfig.class})
public class HabitLoopAutoConfiguration {
}

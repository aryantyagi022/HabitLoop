package com.habitloop.analytics.config;

import com.habitloop.common.HabitLoopProperties;
import com.habitloop.common.aws.AwsClientConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;

@Configuration
public class DynamoConfig {

    @Bean
    @ConditionalOnMissingBean
    DynamoDbClient dynamoDbClient(HabitLoopProperties props) {
        return AwsClientConfig.build(DynamoDbClient.builder(), props);
    }

    /** Local convenience only; in AWS the table is provisioned up front and the task role cannot create tables. */
    @Configuration
    @ConditionalOnProperty(name = "habitloop.analytics.create-table", havingValue = "true")
    static class TableInitializer {
        private static final Logger log = LoggerFactory.getLogger(TableInitializer.class);
        private final DynamoDbClient dynamo;
        private final String table;

        TableInitializer(DynamoDbClient dynamo, @Value("${habitloop.analytics.table}") String table) {
            this.dynamo = dynamo;
            this.table = table;
        }

        @EventListener(ApplicationReadyEvent.class)
        void ensureTable() {
            try {
                dynamo.describeTable(b -> b.tableName(table));
            } catch (ResourceNotFoundException e) {
                log.info("Creating DynamoDB table {}", table);
                dynamo.createTable(b -> b.tableName(table)
                        .billingMode(BillingMode.PAY_PER_REQUEST)
                        .attributeDefinitions(
                                AttributeDefinition.builder().attributeName("PK").attributeType(ScalarAttributeType.S).build(),
                                AttributeDefinition.builder().attributeName("SK").attributeType(ScalarAttributeType.S).build())
                        .keySchema(
                                KeySchemaElement.builder().attributeName("PK").keyType(KeyType.HASH).build(),
                                KeySchemaElement.builder().attributeName("SK").keyType(KeyType.RANGE).build()));
                dynamo.waiter().waitUntilTableExists(b -> b.tableName(table));
                dynamo.updateTimeToLive(b -> b.tableName(table)
                        .timeToLiveSpecification(t -> t.attributeName("ttl").enabled(true)));
            }
        }
    }
}

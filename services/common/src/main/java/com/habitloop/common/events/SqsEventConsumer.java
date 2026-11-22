package com.habitloop.common.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * Long-polls an SQS queue that is the target of an EventBridge rule.
 * <ul>
 *   <li>Success: message deleted.</li>
 *   <li>Failure: message is NOT deleted; it re-appears after the visibility timeout (retry) and, after
 *   maxReceiveCount attempts, SQS moves it to the dead-letter queue.</li>
 * </ul>
 * Handlers must be idempotent because SQS is at-least-once.
 */
public class SqsEventConsumer implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(SqsEventConsumer.class);

    private final SqsClient sqs;
    private final ObjectMapper mapper;
    private final String queueUrl;
    private final String name;
    private final MeterRegistry registry;
    /** (detailType, detail) handler. */
    private final BiConsumer<String, JsonNode> handler;
    private volatile boolean running;
    private Thread worker;

    public SqsEventConsumer(SqsClient sqs, ObjectMapper mapper, String queueUrl, String name,
                            MeterRegistry registry, BiConsumer<String, JsonNode> handler) {
        this.sqs = sqs;
        this.mapper = mapper;
        this.queueUrl = queueUrl;
        this.name = name;
        this.registry = registry;
        this.handler = handler;
    }

    @Override
    public void start() {
        running = true;
        worker = new Thread(this::loop, "sqs-" + name);
        worker.setDaemon(true);
        worker.start();
        log.info("SQS consumer '{}' started for {}", name, queueUrl);
    }

    private void loop() {
        while (running) {
            try {
                List<Message> messages = sqs.receiveMessage(r -> r.queueUrl(queueUrl)
                        .maxNumberOfMessages(10).waitTimeSeconds(20)).messages();
                for (Message m : messages) {
                    process(m);
                }
            } catch (Exception e) {
                if (running) {
                    log.warn("SQS poll error on {}: {}", name, e.getMessage());
                    sleep(5000);
                }
            }
        }
    }

    void process(Message m) {
        try {
            JsonNode event = mapper.readTree(m.body());
            String detailType = event.path("detail-type").asText();
            handler.accept(detailType, event.path("detail"));
            sqs.deleteMessage(r -> r.queueUrl(queueUrl).receiptHandle(m.receiptHandle()));
            registry.counter("habitloop.events.consumed", "queue", name, "type", detailType).increment();
        } catch (Exception e) {
            registry.counter("habitloop.events.consume.failures", "queue", name).increment();
            log.error("EVENT_PROCESSING_FAILED queue={} messageId={} error={}", name, m.messageId(), e.getMessage(), e);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void stop() {
        running = false;
        if (worker != null) {
            worker.interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}

package ai.docuvault.ingestion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class IngestionProducer {

    private static final Logger log = LoggerFactory.getLogger(IngestionProducer.class);

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final String topic;

    public IngestionProducer(
            KafkaTemplate<String, Object> kafkaTemplate,
            @Value("${docuvault.ingestion.topic}") String topic) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
    }

    public void publish(DocumentUploadedEvent event) {
        // Keyed by document id so retries for the same document stay ordered.
        kafkaTemplate.send(topic, event.documentId().toString(), event)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Failed to publish ingestion event for document {}", event.documentId(), ex);
                    }
                });
    }
}

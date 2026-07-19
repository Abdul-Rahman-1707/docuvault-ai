package ai.docuvault.ingestion;

import java.util.UUID;

public record DocumentUploadedEvent(UUID documentId, UUID userId) {
}

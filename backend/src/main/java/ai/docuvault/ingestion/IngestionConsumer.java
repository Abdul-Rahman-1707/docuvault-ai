package ai.docuvault.ingestion;

import ai.docuvault.document.Document;
import ai.docuvault.document.DocumentRepository;
import ai.docuvault.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Consumes upload events and runs the ingestion pipeline:
 * parse (Tika) -> chunk -> embed -> store in pgvector.
 * Failures are retried with backoff and eventually dead-lettered
 * (see {@link ai.docuvault.config.KafkaConfig}).
 */
@Component
public class IngestionConsumer {

    private static final Logger log = LoggerFactory.getLogger(IngestionConsumer.class);

    private final DocumentRepository documentRepository;
    private final StorageService storageService;
    private final ChunkingService chunkingService;
    private final VectorStore vectorStore;

    public IngestionConsumer(
            DocumentRepository documentRepository,
            StorageService storageService,
            ChunkingService chunkingService,
            VectorStore vectorStore) {
        this.documentRepository = documentRepository;
        this.storageService = storageService;
        this.chunkingService = chunkingService;
        this.vectorStore = vectorStore;
    }

    @KafkaListener(topics = "${docuvault.ingestion.topic}")
    @Transactional
    public void onDocumentUploaded(DocumentUploadedEvent event) {
        Document document = documentRepository.findById(event.documentId()).orElse(null);
        if (document == null) {
            log.warn("Ingestion event for unknown document {}", event.documentId());
            return;
        }

        log.info("Ingesting document {} ({})", document.getId(), document.getFilename());
        document.markProcessing();
        documentRepository.saveAndFlush(document);

        try {
            var reader = new TikaDocumentReader(storageService.load(document.getStoragePath()));
            List<org.springframework.ai.document.Document> parsed = reader.get();
            List<org.springframework.ai.document.Document> chunks = chunkingService.chunk(parsed);

            chunks.forEach(chunk -> chunk.getMetadata().putAll(Map.of(
                    "documentId", document.getId().toString(),
                    "userId", document.getUserId().toString(),
                    "filename", document.getFilename())));

            vectorStore.add(chunks);

            document.markCompleted(chunks.size());
            documentRepository.save(document);
            log.info("Document {} ingested into {} chunks", document.getId(), chunks.size());
        } catch (Exception e) {
            document.markFailed(e.getMessage());
            documentRepository.save(document);
            // Rethrow so the error handler retries and eventually dead-letters.
            throw new IllegalStateException("Ingestion failed for document " + document.getId(), e);
        }
    }
}

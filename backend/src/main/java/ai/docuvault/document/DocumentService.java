package ai.docuvault.document;

import ai.docuvault.common.ApiException;
import ai.docuvault.document.dto.DocumentResponse;
import ai.docuvault.ingestion.DocumentUploadedEvent;
import ai.docuvault.ingestion.IngestionProducer;
import ai.docuvault.storage.StorageService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class DocumentService {

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "application/pdf",
            "text/plain",
            "text/markdown",
            "text/csv",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    private final DocumentRepository documentRepository;
    private final StorageService storageService;
    private final IngestionProducer ingestionProducer;

    public DocumentService(
            DocumentRepository documentRepository,
            StorageService storageService,
            IngestionProducer ingestionProducer) {
        this.documentRepository = documentRepository;
        this.storageService = storageService;
        this.ingestionProducer = ingestionProducer;
    }

    @Transactional
    public DocumentResponse upload(UUID userId, MultipartFile file) {
        if (file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "File is empty");
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType)) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Unsupported file type: " + contentType);
        }

        String originalName = file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename();
        String key = userId + "/" + UUID.randomUUID() + "-" + originalName.replaceAll("[^a-zA-Z0-9._-]", "_");
        String storagePath = storageService.store(file, key);

        Document document = new Document(userId, originalName, contentType, file.getSize(), storagePath);
        documentRepository.save(document);

        ingestionProducer.publish(new DocumentUploadedEvent(document.getId(), userId));
        return DocumentResponse.from(document);
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> list(UUID userId) {
        return documentRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(DocumentResponse::from)
                .toList();
    }

    @Transactional
    public void delete(UUID userId, UUID documentId) {
        Document document = documentRepository.findByIdAndUserId(documentId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Document not found"));
        storageService.delete(document.getStoragePath());
        documentRepository.delete(document);
    }
}

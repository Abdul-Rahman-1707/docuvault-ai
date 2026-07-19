package ai.docuvault.ingestion;

import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Splits parsed documents into token-bounded chunks suitable for embedding.
 * Chunk size is tuned so that several retrieved chunks plus the question fit
 * comfortably inside the chat model's context.
 */
@Service
public class ChunkingService {

    private final TokenTextSplitter splitter;

    public ChunkingService(@Value("${docuvault.ingestion.chunk-size:512}") int chunkSize) {
        this.splitter = new TokenTextSplitter(chunkSize, 200, 10, 10000, true);
    }

    public List<Document> chunk(List<Document> documents) {
        return splitter.apply(documents);
    }
}

package ai.docuvault.ingestion;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ChunkingServiceTest {

    private final ChunkingService chunkingService = new ChunkingService(128);

    @Test
    void splitsLongTextIntoMultipleChunks() {
        String longText = "Spring AI brings retrieval augmented generation to the JVM. ".repeat(200);
        Document source = new Document(longText, Map.of("filename", "test.txt"));

        List<Document> chunks = chunkingService.chunk(List.of(source));

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.getText()).isNotBlank());
    }

    @Test
    void preservesSourceMetadataOnChunks() {
        Document source = new Document("Short document body. ".repeat(100), Map.of("filename", "meta.txt"));

        List<Document> chunks = chunkingService.chunk(List.of(source));

        assertThat(chunks).isNotEmpty();
        assertThat(chunks.getFirst().getMetadata()).containsEntry("filename", "meta.txt");
    }

    @Test
    void shortDocumentStaysAsSingleChunk() {
        Document source = new Document("Just one small sentence.", Map.of());

        List<Document> chunks = chunkingService.chunk(List.of(source));

        assertThat(chunks).hasSize(1);
    }
}

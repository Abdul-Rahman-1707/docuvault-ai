package ai.docuvault.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ChatRequest(
        UUID conversationId,
        UUID documentId,
        @NotBlank @Size(max = 4000) String message) {
}

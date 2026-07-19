package ai.docuvault.chat.dto;

import ai.docuvault.chat.ChatMessageEntity;

import java.time.Instant;
import java.util.UUID;

public record ChatMessageResponse(UUID id, String role, String content, String sources, Instant createdAt) {

    public static ChatMessageResponse from(ChatMessageEntity message) {
        return new ChatMessageResponse(
                message.getId(),
                message.getRole(),
                message.getContent(),
                message.getSources(),
                message.getCreatedAt());
    }
}

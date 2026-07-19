package ai.docuvault.chat;

import ai.docuvault.chat.dto.ChatMessageResponse;
import ai.docuvault.chat.dto.ChatRequest;
import ai.docuvault.chat.dto.ConversationResponse;
import ai.docuvault.common.ApiException;
import ai.docuvault.user.SecurityUser;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final RagService ragService;
    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;

    public ChatController(
            RagService ragService,
            ConversationRepository conversationRepository,
            ChatMessageRepository chatMessageRepository) {
        this.ragService = ragService;
        this.conversationRepository = conversationRepository;
        this.chatMessageRepository = chatMessageRepository;
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> stream(
            @AuthenticationPrincipal SecurityUser user,
            @Valid @RequestBody ChatRequest request) {
        return ragService.streamChat(user.getId(), request);
    }

    @GetMapping("/conversations")
    public List<ConversationResponse> conversations(@AuthenticationPrincipal SecurityUser user) {
        return conversationRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(ConversationResponse::from)
                .toList();
    }

    @GetMapping("/conversations/{id}/messages")
    public List<ChatMessageResponse> messages(
            @AuthenticationPrincipal SecurityUser user,
            @PathVariable UUID id) {
        conversationRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conversation not found"));
        return chatMessageRepository.findByConversationIdOrderByCreatedAtAsc(id).stream()
                .map(ChatMessageResponse::from)
                .toList();
    }
}

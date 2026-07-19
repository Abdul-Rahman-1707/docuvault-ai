package ai.docuvault.chat;

import ai.docuvault.chat.dto.ChatRequest;
import ai.docuvault.chat.dto.SourceCitation;
import ai.docuvault.common.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.UUID;

/**
 * Retrieval-augmented generation: retrieves the user's most relevant document
 * chunks from pgvector, grounds Claude's answer in them, and streams the
 * response as Server-Sent Events with source citations.
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    private static final String SYSTEM_PROMPT = """
            You are DocuVault, an assistant that answers questions strictly from the
            user's uploaded documents. Use only the context below to answer. If the
            context does not contain the answer, say so plainly — never invent facts.
            Cite the filename you drew each fact from when it helps the user.

            Context:
            %s
            """;

    private final ChatClient chatClient;
    private final VectorStore vectorStore;
    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ObjectMapper objectMapper;
    private final int topK;
    private final double similarityThreshold;

    public RagService(
            ChatClient.Builder chatClientBuilder,
            VectorStore vectorStore,
            ConversationRepository conversationRepository,
            ChatMessageRepository chatMessageRepository,
            ObjectMapper objectMapper,
            @Value("${docuvault.rag.top-k}") int topK,
            @Value("${docuvault.rag.similarity-threshold}") double similarityThreshold) {
        this.chatClient = chatClientBuilder.build();
        this.vectorStore = vectorStore;
        this.conversationRepository = conversationRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.objectMapper = objectMapper;
        this.topK = topK;
        this.similarityThreshold = similarityThreshold;
    }

    public Flux<ServerSentEvent<String>> streamChat(UUID userId, ChatRequest request) {
        Conversation conversation = resolveConversation(userId, request);
        chatMessageRepository.save(
                new ChatMessageEntity(conversation.getId(), "user", request.message(), null));

        List<Document> retrieved = retrieve(userId, request);
        List<SourceCitation> citations = retrieved.stream()
                .map(doc -> new SourceCitation(
                        String.valueOf(doc.getMetadata().get("documentId")),
                        String.valueOf(doc.getMetadata().get("filename")),
                        snippet(doc.getText())))
                .toList();

        String context = retrieved.isEmpty()
                ? "(no relevant documents found)"
                : retrieved.stream()
                        .map(doc -> "[%s]\n%s".formatted(doc.getMetadata().get("filename"), doc.getText()))
                        .reduce("", (a, b) -> a + "\n---\n" + b);

        List<Message> history = chatMessageRepository
                .findByConversationIdOrderByCreatedAtAsc(conversation.getId()).stream()
                .limit(20)
                .map(m -> "user".equals(m.getRole())
                        ? (Message) new UserMessage(m.getContent())
                        : new AssistantMessage(m.getContent()))
                .toList();

        StringBuilder assistantReply = new StringBuilder();

        Flux<ServerSentEvent<String>> meta = Flux.just(
                event("conversation", conversation.getId().toString()),
                event("sources", toJson(citations)));

        Flux<ServerSentEvent<String>> tokens = chatClient.prompt()
                .system(SYSTEM_PROMPT.formatted(context))
                .messages(history)
                .stream()
                .content()
                .doOnNext(assistantReply::append)
                .map(token -> event("message", token));

        Mono<ServerSentEvent<String>> done = Mono.fromCallable(() -> {
                    chatMessageRepository.save(new ChatMessageEntity(
                            conversation.getId(), "assistant", assistantReply.toString(), toJson(citations)));
                    return event("done", "");
                })
                .subscribeOn(Schedulers.boundedElastic());

        return Flux.concat(meta, tokens, done)
                .doOnError(e -> log.error("Chat stream failed for conversation {}", conversation.getId(), e));
    }

    private Conversation resolveConversation(UUID userId, ChatRequest request) {
        if (request.conversationId() != null) {
            return conversationRepository.findByIdAndUserId(request.conversationId(), userId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conversation not found"));
        }
        String title = request.message().length() > 60
                ? request.message().substring(0, 60) + "…"
                : request.message();
        return conversationRepository.save(new Conversation(userId, title));
    }

    private List<Document> retrieve(UUID userId, ChatRequest request) {
        var builder = new FilterExpressionBuilder();
        Filter.Expression filter = request.documentId() == null
                ? builder.eq("userId", userId.toString()).build()
                : builder.and(
                        builder.eq("userId", userId.toString()),
                        builder.eq("documentId", request.documentId().toString())).build();

        return vectorStore.similaritySearch(SearchRequest.builder()
                .query(request.message())
                .topK(topK)
                .similarityThreshold(similarityThreshold)
                .filterExpression(filter)
                .build());
    }

    private static String snippet(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 240 ? text : text.substring(0, 240) + "…";
    }

    private String toJson(List<SourceCitation> citations) {
        try {
            return objectMapper.writeValueAsString(citations);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private static ServerSentEvent<String> event(String name, String data) {
        return ServerSentEvent.<String>builder().event(name).data(data).build();
    }
}

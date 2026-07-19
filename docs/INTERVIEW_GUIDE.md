# DocuVault AI — Interview Guide

How to talk about this project in interviews: the 30-second pitch, the architecture story, and answers to the questions interviewers actually ask. Everything here maps to real code in this repo — read the referenced classes so the answers are yours, not memorized.

---

## The 30-second pitch

> "I built DocuVault AI, an enterprise-style RAG platform. Users upload documents and chat with them — the AI answers only from their own content, streams tokens live, and cites its sources. Under the hood it's Spring Boot 3 on Java 21, with an event-driven ingestion pipeline over Kafka, embeddings in Postgres with pgvector, Claude for generation through Spring AI, Redis rate limiting, JWT auth, and a React/TypeScript frontend. It runs locally on Docker Compose and deploys to AWS with Terraform — ECS Fargate, RDS, ElastiCache, S3."

Follow with one sentence about *why*: "I wanted to build the kind of AI feature enterprise Java teams are actually shipping right now — not a toy chatbot, but an async, multi-tenant, observable system."

---

## Walk me through the architecture

Tell it as two stories: **the write path** and **the read path**.

**Write path (ingestion)** — `DocumentService` → Kafka → `IngestionConsumer`:
1. User uploads a PDF. The API validates it, writes the blob to storage (`StorageService` — local disk or S3), saves a `Document` row with status `PENDING`, publishes a `DocumentUploadedEvent` to Kafka, and returns `202 Accepted` immediately.
2. A Kafka consumer picks up the event, parses the file with Apache Tika, splits the text into ~512-token chunks (`ChunkingService` wrapping Spring AI's `TokenTextSplitter`), stamps each chunk with `userId`/`documentId`/`filename` metadata, and calls `vectorStore.add()` — Spring AI embeds each chunk via OpenAI and inserts the vectors into pgvector.
3. Status transitions `PENDING → PROCESSING → COMPLETED` (or `FAILED`). The frontend polls and shows live status.

**Read path (RAG query)** — `RagService`:
1. User asks a question. The service runs a similarity search in pgvector — top-6 chunks by cosine distance, above a similarity threshold, **always filtered to that user's `userId`**.
2. The retrieved chunks are assembled into a grounded system prompt that instructs Claude to answer only from the context and admit when the answer isn't there.
3. The answer streams back token-by-token over Server-Sent Events; the first SSE events carry the conversation id and the source citations, then `message` events carry tokens, then `done`.
4. The full exchange is persisted so conversations are resumable with history.

---

## "Why did you…" — design decision Q&A

### Why Kafka for ingestion instead of just processing the upload synchronously?

Parsing + chunking + embedding a large PDF takes seconds to minutes and calls an external API (embeddings). Doing that in the request thread means slow uploads, timeouts, and a failed embedding call failing the whole upload. With Kafka the upload returns `202` in milliseconds, ingestion retries independently with exponential backoff, and a poison message (corrupt PDF) lands in a dead-letter topic (`documents.uploaded.DLT`) instead of blocking the partition. It also decouples scaling — I can add consumer instances without touching the API. See `KafkaConfig` (retry/DLT wiring) and `IngestionConsumer`.

*Honest caveat if pushed:* for this traffic volume a simple `@Async` queue would work; Kafka is here because it's the pattern that survives real scale — durable, replayable, and consumer-group-scalable.

### Why pgvector instead of Pinecone/Weaviate/a dedicated vector DB?

Three reasons: (1) **operational simplicity** — I already run Postgres for users/documents/conversations; one database means one backup story, one connection pool, transactional consistency between metadata and vectors. (2) **Relational filtering** — my retrieval always filters on `userId` metadata; pgvector does filtered ANN search natively. (3) **It's what enterprises pick first** — most teams adding RAG to an existing Java stack reach for pgvector before adding a new vendor. I use an HNSW index with cosine distance. If I outgrew it (hundreds of millions of vectors, heavy QPS), I'd evaluate a dedicated store — the `VectorStore` abstraction in Spring AI makes that a config change, not a rewrite.

### Why Claude for chat but OpenAI for embeddings?

Anthropic doesn't offer an embeddings API, so the pragmatic split is Claude for generation (strong grounded-answering behavior) and OpenAI's `text-embedding-3-small` for vectors (cheap, 1536 dimensions, well-supported). Spring AI made the split trivial — `spring.ai.model.chat=anthropic`, `spring.ai.model.embedding=openai` — and either side can be swapped by configuration.

### How do you prevent users from seeing each other's documents?

Defense in depth, three layers: (1) every vector chunk carries `userId` metadata and **every** similarity search includes a `userId` filter expression built server-side from the authenticated principal — the client never supplies it; (2) all JPA queries are scoped (`findByIdAndUserId`); (3) JWT authentication establishes the principal, and the `SecurityUser` id comes from the database, not the token payload. There is no code path that searches vectors unfiltered.

### How do you deal with hallucinations?

You can't eliminate them, but you can corner them: (1) the system prompt restricts the model to the retrieved context and explicitly tells it to say when the answer isn't there; (2) a similarity threshold means garbage context isn't injected when nothing relevant exists — the model is told "no relevant documents found"; (3) source citations are returned with every answer, so the user can verify claims against the actual snippets. The roadmap item I'd do next is an evaluation harness: sample Q&A pairs scored for faithfulness against the retrieved context.

### Why SSE instead of WebSockets for streaming?

Token streaming is strictly server→client — I don't need a bidirectional channel. SSE is plain HTTP: it goes through proxies and load balancers without special config (my nginx and ALB configs just disable buffering), reconnects are simple, and there's no connection-upgrade handshake to manage. One nuance: native `EventSource` can't send POST bodies or `Authorization` headers, so the frontend uses `fetch` with a `ReadableStream` and parses SSE frames manually (`streamSse` in `client.ts`).

### Why do chunks matter? How did you pick the chunk size?

Embeddings capture one "idea" per vector — embed a whole 50-page document and everything blurs together; embed single sentences and you lose context. ~512 tokens with overlap-friendly splitting on natural boundaries is a solid middle ground: big enough to carry meaning, small enough that top-6 retrieved chunks plus the question and history fit comfortably in the prompt. The size is a config property, so it's tunable per corpus.

### What are virtual threads doing for you?

`spring.threads.virtual.enabled=true` makes Tomcat serve each request on a JDK 21 virtual thread. This app is heavily I/O-bound — DB, Redis, Kafka, two external AI APIs — so platform threads would sit blocked; virtual threads make thread-per-request cheap without rewriting anything reactive. The one deliberately reactive edge is the chat stream (Reactor `Flux` from Spring AI), where I use `Schedulers.boundedElastic()` for the blocking JPA save at stream completion so I never block an event-loop thread.

### Why JWT and not sessions?

The API is stateless — any instance can serve any request, which matters on ECS where tasks come and go. A signed HS256 token carries only the subject (email); the user record and role are loaded fresh from the DB on each request, so revoking a user takes effect immediately. Trade-offs I can discuss: token revocation before expiry needs a denylist (Redis would fit), and I'd move to short-lived access + refresh tokens for a production hardening pass.

### Why rate-limit only the chat endpoints, and why Redis?

Every chat request costs real money — an embedding call plus an LLM call. The limiter (fixed window, 30 req/min/user) sits on exactly that path. It lives in Redis rather than in-memory so the limit holds across multiple backend instances. Fixed-window is deliberately simple; I can explain the burst-at-window-boundary weakness and that a sliding-window or token-bucket (e.g. Bucket4j) is the upgrade path.

### Tell me about the AWS deployment.

Terraform provisions: a VPC with public/private subnets across two AZs; an ALB doing path-based routing (`/api/*` → backend, everything else → frontend); ECS Fargate services for backend, frontend, and a single-node Kafka broker discovered via Cloud Map DNS; RDS Postgres 16 (pgvector extension created at app startup); ElastiCache Redis; S3 for document blobs. Secrets live in SSM Parameter Store and are injected into tasks at startup; the backend's S3 access uses the **task IAM role** — no static AWS keys anywhere. The storage swap is a Spring `@ConditionalOnProperty`: `STORAGE_TYPE=s3` activates `S3StorageService` instead of local disk.

*Honest caveats (say them before the interviewer does):* single NAT gateway and single-AZ RDS to keep demo cost down; Kafka-in-a-container would be MSK in production; the ALB is HTTP — production gets ACM + HTTPS + a WAF.

### What would you improve next? (have 3 ready)

1. **Retrieval quality** — hybrid search (BM25 + vector) with a reranking step; measure with a faithfulness eval harness.
2. **Resilience** — outbox pattern for the upload event (right now the DB write and Kafka publish aren't atomic; a crash between them loses the event — the outbox + Debezium/poller fixes that).
3. **Auth hardening** — refresh tokens, token denylist in Redis, and per-org workspaces for team document sharing.

Naming the outbox gap yourself is a power move — it shows you know where the bodies are buried in your own design.

---

## Likely follow-up questions (short answers)

- **"What happens if the embedding API is down?"** Ingestion fails, the error handler retries 3× with exponential backoff, then dead-letters. The document shows `FAILED` with the error; uploads are unaffected. Re-ingestion = replaying the DLT message.
- **"What happens if two consumers process the same event?"** Events are keyed by document id, so one partition → one consumer in the group. Redelivery after a crash can re-process; `vectorStore.add` would duplicate chunks — I'd make ingestion idempotent by deleting existing vectors for that documentId first (small, honest known-gap).
- **"How big can an upload be?"** 25 MB cap at Spring multipart level; Tika handles PDF/Word/Markdown/CSV/plain text; unsupported types are rejected with 415 before touching storage.
- **"Where does conversation memory live?"** Postgres. The last 20 messages are replayed into the prompt as history, so follow-up questions work. Long-term I'd summarize old turns instead of truncating.
- **"How do you observe it?"** Actuator + Micrometer → Prometheus → Grafana. Interesting metrics: ingestion consumer lag (Kafka), chat request latency, LLM token counts. Container Insights on ECS in the cloud.
- **"Why Spring AI instead of calling the APIs directly?"** Portability (models are config), the `VectorStore`/`ChatClient` abstractions, built-in Tika reader and token splitter, and streaming support out of the box. I can still drop to the provider SDK if I need a feature the abstraction doesn't expose.

---

## Resume bullet points (pick 3–4)

- Built an enterprise RAG platform (Spring Boot 3, Java 21, Spring AI) enabling users to chat with uploaded documents via Claude, with streamed SSE responses and per-answer source citations
- Designed an event-driven ingestion pipeline (Apache Kafka) with exponential-backoff retries and dead-letter handling, processing documents through Tika parsing, token-based chunking, and OpenAI embeddings into PostgreSQL/pgvector (HNSW)
- Enforced multi-tenant isolation via metadata-filtered vector search and JWT-secured, stateless REST APIs; protected LLM endpoints with Redis-backed rate limiting
- Deployed to AWS with Terraform — ECS Fargate, ALB path routing, RDS, ElastiCache, S3 with IAM task roles — plus Docker Compose, Prometheus/Grafana observability, and GitHub Actions CI with Testcontainers integration tests

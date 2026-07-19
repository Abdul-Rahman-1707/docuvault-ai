import { useEffect, useRef, useState, type FormEvent } from "react";
import { api, streamSse } from "../api/client";
import type {
  ChatMessageResponse,
  ConversationResponse,
  SourceCitation,
} from "../api/types";

interface DisplayMessage {
  role: "user" | "assistant";
  content: string;
  sources: SourceCitation[];
}

function parseSources(raw: string | null): SourceCitation[] {
  if (!raw) return [];
  try {
    return JSON.parse(raw) as SourceCitation[];
  } catch {
    return [];
  }
}

export default function ChatPage() {
  const [conversations, setConversations] = useState<ConversationResponse[]>([]);
  const [activeConversation, setActiveConversation] = useState<string | null>(null);
  const [messages, setMessages] = useState<DisplayMessage[]>([]);
  const [input, setInput] = useState("");
  const [streaming, setStreaming] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const bottomRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    void api
      .get<ConversationResponse[]>("/api/chat/conversations")
      .then(setConversations)
      .catch(() => undefined);
  }, []);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages]);

  async function openConversation(id: string) {
    setActiveConversation(id);
    setError(null);
    const history = await api.get<ChatMessageResponse[]>(
      `/api/chat/conversations/${id}/messages`,
    );
    setMessages(
      history.map((m) => ({
        role: m.role,
        content: m.content,
        sources: parseSources(m.sources),
      })),
    );
  }

  function newConversation() {
    setActiveConversation(null);
    setMessages([]);
    setError(null);
  }

  async function handleSend(e: FormEvent) {
    e.preventDefault();
    const question = input.trim();
    if (!question || streaming) return;

    setInput("");
    setError(null);
    setStreaming(true);
    setMessages((prev) => [
      ...prev,
      { role: "user", content: question, sources: [] },
      { role: "assistant", content: "", sources: [] },
    ]);

    await streamSse(
      "/api/chat/stream",
      { conversationId: activeConversation, message: question },
      {
        onEvent: (event, data) => {
          if (event === "conversation") {
            setActiveConversation((current) => current ?? data);
            void api
              .get<ConversationResponse[]>("/api/chat/conversations")
              .then(setConversations)
              .catch(() => undefined);
          } else if (event === "sources") {
            const sources = parseSources(data);
            setMessages((prev) => {
              const next = [...prev];
              next[next.length - 1] = { ...next[next.length - 1], sources };
              return next;
            });
          } else if (event === "message") {
            setMessages((prev) => {
              const next = [...prev];
              const last = next[next.length - 1];
              next[next.length - 1] = { ...last, content: last.content + data };
              return next;
            });
          }
        },
        onError: (err) => {
          setError(err.message);
          setStreaming(false);
        },
        onDone: () => setStreaming(false),
      },
    );
  }

  return (
    <div className="chat-layout">
      <aside className="chat-sidebar">
        <button onClick={newConversation}>+ New chat</button>
        <ul>
          {conversations.map((c) => (
            <li key={c.id}>
              <button
                className={c.id === activeConversation ? "active" : ""}
                onClick={() => void openConversation(c.id)}
              >
                {c.title}
              </button>
            </li>
          ))}
        </ul>
      </aside>

      <section className="chat-main">
        <div className="chat-messages">
          {messages.length === 0 && (
            <div className="empty-state">
              <p>Ask a question about your uploaded documents.</p>
            </div>
          )}
          {messages.map((m, i) => (
            <div key={i} className={`bubble ${m.role}`}>
              <div className="bubble-content">{m.content || (streaming ? "…" : "")}</div>
              {m.sources.length > 0 && (
                <details className="sources">
                  <summary>{m.sources.length} source(s)</summary>
                  <ul>
                    {m.sources.map((s, j) => (
                      <li key={j}>
                        <strong>{s.filename}</strong>
                        <p>{s.snippet}</p>
                      </li>
                    ))}
                  </ul>
                </details>
              )}
            </div>
          ))}
          <div ref={bottomRef} />
        </div>

        {error && <p className="error">{error}</p>}

        <form className="chat-input" onSubmit={handleSend}>
          <input
            value={input}
            onChange={(e) => setInput(e.target.value)}
            placeholder="Ask your documents…"
            disabled={streaming}
          />
          <button type="submit" disabled={streaming || !input.trim()}>
            {streaming ? "Thinking…" : "Send"}
          </button>
        </form>
      </section>
    </div>
  );
}

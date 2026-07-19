export interface AuthResponse {
  token: string;
  email: string;
  fullName: string;
}

export type DocumentStatus = "PENDING" | "PROCESSING" | "COMPLETED" | "FAILED";

export interface DocumentResponse {
  id: string;
  filename: string;
  contentType: string | null;
  sizeBytes: number;
  status: DocumentStatus;
  errorMessage: string | null;
  chunkCount: number;
  createdAt: string;
}

export interface ConversationResponse {
  id: string;
  title: string;
  createdAt: string;
}

export interface ChatMessageResponse {
  id: string;
  role: "user" | "assistant";
  content: string;
  sources: string | null;
  createdAt: string;
}

export interface SourceCitation {
  documentId: string;
  filename: string;
  snippet: string;
}

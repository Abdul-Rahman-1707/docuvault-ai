import { useCallback, useEffect, useRef, useState } from "react";
import { api } from "../api/client";
import type { DocumentResponse } from "../api/types";

const STATUS_LABELS: Record<DocumentResponse["status"], string> = {
  PENDING: "⏳ Queued",
  PROCESSING: "⚙️ Processing",
  COMPLETED: "✅ Ready",
  FAILED: "❌ Failed",
};

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export default function DocumentsPage() {
  const [documents, setDocuments] = useState<DocumentResponse[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [uploading, setUploading] = useState(false);
  const fileInput = useRef<HTMLInputElement>(null);

  const refresh = useCallback(async () => {
    try {
      setDocuments(await api.get<DocumentResponse[]>("/api/documents"));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load documents");
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  // Poll while any document is still being ingested.
  useEffect(() => {
    const hasInFlight = documents.some(
      (d) => d.status === "PENDING" || d.status === "PROCESSING",
    );
    if (!hasInFlight) return;
    const interval = setInterval(() => void refresh(), 3000);
    return () => clearInterval(interval);
  }, [documents, refresh]);

  async function handleUpload(files: FileList | null) {
    if (!files || files.length === 0) return;
    setError(null);
    setUploading(true);
    try {
      for (const file of Array.from(files)) {
        const form = new FormData();
        form.append("file", file);
        await api.postForm<DocumentResponse>("/api/documents", form);
      }
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Upload failed");
    } finally {
      setUploading(false);
      if (fileInput.current) fileInput.current.value = "";
    }
  }

  async function handleDelete(id: string) {
    try {
      await api.delete(`/api/documents/${id}`);
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Delete failed");
    }
  }

  return (
    <div className="page">
      <div className="page-header">
        <h1>Your documents</h1>
        <button onClick={() => fileInput.current?.click()} disabled={uploading}>
          {uploading ? "Uploading…" : "Upload document"}
        </button>
        <input
          ref={fileInput}
          type="file"
          hidden
          multiple
          accept=".pdf,.txt,.md,.csv,.doc,.docx"
          onChange={(e) => void handleUpload(e.target.files)}
        />
      </div>

      {error && <p className="error">{error}</p>}

      {documents.length === 0 ? (
        <div className="empty-state">
          <p>No documents yet. Upload a PDF, Word document, or text file to get started.</p>
        </div>
      ) : (
        <table className="doc-table">
          <thead>
            <tr>
              <th>Name</th>
              <th>Size</th>
              <th>Status</th>
              <th>Chunks</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {documents.map((doc) => (
              <tr key={doc.id}>
                <td>{doc.filename}</td>
                <td>{formatBytes(doc.sizeBytes)}</td>
                <td title={doc.errorMessage ?? undefined}>{STATUS_LABELS[doc.status]}</td>
                <td>{doc.chunkCount || "—"}</td>
                <td>
                  <button className="btn-secondary" onClick={() => void handleDelete(doc.id)}>
                    Delete
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}

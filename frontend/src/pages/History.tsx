import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { request } from "../lib/api";
import { useI18n } from "../lib/i18n";

type HistoryItem = {
  id: number;
  workId: number;
  sourceId: string | null;
  workTitle: string | null;
  chapterId: number;
  chapterNumber: number | null;
  chapterTitle: string | null;
  readAt: string;
};
type HistoryPage = { content: HistoryItem[]; page: number; size: number; total: number };

export default function History() {
  const { t } = useI18n();
  const [items, setItems] = useState<HistoryItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const res = await request("/v1/history?page=0&size=20");
      if (!res.ok) throw new Error("failed");
      setItems(((await res.json()) as HistoryPage).content);
    } catch {
      setError(t("history.error"));
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    void load();
  }, [load]);

  const remove = async (id: number) => {
    const res = await request(`/v1/history/${id}`, { method: "DELETE" });
    if (res.ok) setItems((list) => list.filter((h) => h.id !== id));
  };

  return (
    <div style={{ padding: 16, background: "#0b0d10", color: "#e6e6e6", minHeight: "100vh" }}>
      <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", marginBottom: 12 }}>
        <h1 style={{ fontSize: 20, margin: 0 }}>{t("history.title")}</h1>
        <Link to="/library" style={{ color: "#7fb2ff" }}>{t("history.library")}</Link>
      </div>

      {loading && <p>{t("common.loading")}</p>}
      {error && <p role="alert" style={{ color: "#ff8a80" }}>{error}</p>}
      {!loading && !error && items.length === 0 && <p style={{ opacity: 0.7 }}>{t("history.empty")}</p>}

      {!loading && !error && items.map((h) => (
        <article
          key={h.id}
          style={{ background: "#14161a", borderRadius: 10, padding: 12, marginBottom: 8, display: "flex", gap: 12, alignItems: "center" }}
        >
          <div style={{ flex: 1, minWidth: 0 }}>
            <div style={{ fontWeight: 600 }}>{h.workTitle ?? t("history.workFallback", { id: h.workId })}</div>
            <div style={{ opacity: 0.7, fontSize: 13 }}>
              {h.chapterTitle ?? t("history.chapterFallback", { n: h.chapterNumber ?? h.chapterId })} · {new Date(h.readAt).toLocaleString()}
            </div>
          </div>
          <button
            onClick={() => void remove(h.id)}
            style={{ padding: "6px 8px", borderRadius: 8, border: "none", background: "#1c2026", color: "#e6e6e6", cursor: "pointer" }}
          >
            {t("common.remove")}
          </button>
        </article>
      ))}
    </div>
  );
}

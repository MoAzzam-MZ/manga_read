import { FormEvent, useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { request } from "../lib/api";
import { MessageKey, useI18n } from "../lib/i18n";

type SearchItem = { id: string; title: string; coverUrl: string | null; isAdult: boolean | null };
type SearchGroup = { sourceId: string; kind: string; type: string; items: SearchItem[]; total: number };
type SourceError = { sourceId: string; error: { detail?: string } };
type SearchResponse = {
  query: string;
  page: number;
  size: number;
  groups: SearchGroup[];
  errors: SourceError[];
};

const box: React.CSSProperties = { background: "#14161a", color: "#e6e6e6", borderRadius: 10, padding: 10 };

export default function Search() {
  const { t } = useI18n();
  const [input, setInput] = useState("");
  const [query, setQuery] = useState("");
  const [tab, setTab] = useState("all");
  const [result, setResult] = useState<SearchResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  const load = useCallback(async (q: string) => {
    setLoading(true);
    setError("");
    try {
      const res = await request(`/v1/search?q=${encodeURIComponent(q)}&page=0`);
      if (!res.ok) throw new Error("failed");
      setResult((await res.json()) as SearchResponse);
    } catch {
      setResult(null);
      setError(t("search.error"));
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    if (query) void load(query);
  }, [query, load]);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    const q = input.trim();
    if (!q) return;
    setTab("all");
    if (q === query) void load(q);
    else setQuery(q);
  };

  const groups = result?.groups ?? [];
  const tabKey = (id: string) => `search.tab.${id}` as MessageKey;
  const tabLabel = (id: string) => {
    const key = tabKey(id);
    const translated = t(key);
    return translated === key ? id : translated;
  };
  const visible = tab === "all" ? groups : groups.filter((g) => g.sourceId === tab);
  const isEmpty = !loading && !error && result !== null && groups.every((g) => g.items.length === 0);

  const itemLink = (g: SearchGroup, item: SearchItem) =>
    g.kind === "metadata" ? `/meta/${item.id}` : `/work/${g.sourceId}/${item.id}`;

  return (
    <div data-testid="page-search" style={{ padding: 16, background: "#0b0d10", color: "#e6e6e6", minHeight: "100vh" }}>
      <h1 style={{ fontSize: 20, marginTop: 0 }}>{t("search.title")}</h1>
      <form onSubmit={submit} style={{ display: "flex", gap: 8, marginBottom: 12 }}>
        <input
          aria-label={t("search.placeholder")}
          placeholder={t("search.placeholder")}
          value={input}
          onChange={(e) => setInput(e.target.value)}
          style={{ ...box, flex: 1, padding: 8 }}
        />
        <button type="submit" style={{ ...box, padding: "8px 12px", border: "none", cursor: "pointer" }}>
          {t("search.submit")}
        </button>
      </form>

      {result && (
        <div role="tablist" style={{ display: "flex", gap: 6, flexWrap: "wrap", marginBottom: 12 }}>
          {["all", ...groups.map((g) => g.sourceId)].map((id) => (
            <button
              key={id}
              role="tab"
              aria-selected={tab === id}
              onClick={() => setTab(id)}
              style={{ ...box, padding: "6px 10px", border: "none", cursor: "pointer", background: tab === id ? "#2b4a7a" : "#1c2026" }}
            >
              {tabLabel(id)}
            </button>
          ))}
        </div>
      )}

      {result && result.errors.length > 0 && (
        <div role="alert" data-testid="search-errors" style={{ ...box, marginBottom: 12, color: "#ffb74d" }}>
          <div style={{ fontWeight: 600 }}>{t("search.partialFailure")}</div>
          <ul style={{ margin: "6px 0 0", paddingInlineStart: 18 }}>
            {result.errors.map((e) => (
              <li key={e.sourceId}>
                {e.sourceId}: {e.error?.detail ?? t("search.sourceError")}
              </li>
            ))}
          </ul>
        </div>
      )}

      {loading && <p>{t("search.searching")}</p>}
      {error && <p role="alert" style={{ color: "#ff8a80" }}>{error}</p>}
      {isEmpty && <p style={{ opacity: 0.7 }}>{t("search.empty")}</p>}

      {!loading && !error && visible.map((g) => (
        <section key={g.sourceId} data-testid={`group-${g.sourceId}`} style={{ marginBottom: 16 }}>
          <div style={{ fontWeight: 600, marginBottom: 6 }}>{tabLabel(g.sourceId)}</div>
          {g.items.length === 0 && <p style={{ opacity: 0.7 }}>{t("search.groupEmpty")}</p>}
          <div style={{ display: "flex", flexWrap: "wrap", gap: 10 }}>
            {g.items.map((item) => (
              <Link
                key={item.id}
                to={itemLink(g, item)}
                style={{ ...box, width: 130, textDecoration: "none", color: "#e6e6e6" }}
              >
                {item.coverUrl && (
                  <img src={item.coverUrl} alt="" style={{ width: "100%", height: 170, objectFit: "cover", borderRadius: 6 }} />
                )}
                <div style={{ fontSize: 13, marginTop: 6 }}>{item.title}</div>
                {item.isAdult && <span style={{ fontSize: 11, color: "#ff8a80" }}>{t("search.adult")}</span>}
              </Link>
            ))}
          </div>
        </section>
      ))}
    </div>
  );
}

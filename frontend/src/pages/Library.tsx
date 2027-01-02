import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { request } from "../lib/api";
import { useI18n } from "../lib/i18n";

type Category = { id: number; name: string };
type Entry = {
  id: number;
  workId: number | null;
  sourceId: string | null;
  title: string | null;
  coverUrl: string | null;
  anilistId: number | null;
  status: string;
  category: Category | null;
  chaptersRead: number;
};
type LibraryPage = { content: Entry[]; page: number; size: number; total: number };

const box: React.CSSProperties = { background: "#14161a", color: "#e6e6e6", borderRadius: 10, padding: 12 };

export default function Library() {
  const { t } = useI18n();
  const [entries, setEntries] = useState<Entry[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [category, setCategory] = useState("");
  const [sort, setSort] = useState("added");
  const [newCategory, setNewCategory] = useState("");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const query = new URLSearchParams({ sort });
      if (category) query.set("category", category);
      const [libraryRes, categoriesRes] = await Promise.all([
        request(`/v1/library?${query}`),
        request("/v1/categories"),
      ]);
      if (!libraryRes.ok || !categoriesRes.ok) throw new Error("failed");
      const page = (await libraryRes.json()) as LibraryPage;
      setEntries(page.content);
      setCategories((await categoriesRes.json()) as Category[]);
    } catch {
      setError(t("library.error"));
    } finally {
      setLoading(false);
    }
  }, [category, sort, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const remove = async (id: number) => {
    const res = await request(`/v1/library/${id}`, { method: "DELETE" });
    if (res.ok) setEntries((list) => list.filter((e) => e.id !== id));
  };

  const setStatus = async (id: number, status: string) => {
    const res = await request(`/v1/library/${id}`, {
      method: "PATCH",
      body: JSON.stringify({ status }),
    });
    if (res.ok) {
      const updated = (await res.json()) as Entry;
      setEntries((list) => list.map((e) => (e.id === id ? updated : e)));
    }
  };

  const addCategory = async () => {
    const name = newCategory.trim();
    if (!name) return;
    const res = await request("/v1/categories", { method: "POST", body: JSON.stringify({ name }) });
    if (res.ok) {
      const created = (await res.json()) as Category;
      setCategories((list) => [...list, created]);
      setNewCategory("");
    }
  };

  return (
    <div style={{ display: "flex", flexWrap: "wrap", gap: 16, padding: 16, background: "#0b0d10", color: "#e6e6e6", minHeight: "100vh" }}>
      <aside style={{ ...box, flex: "1 1 180px", minWidth: 160 }}>
        <div style={{ fontWeight: 600, marginBottom: 8 }}>{t("library.categories")}</div>
        <button style={chip(category === "")} onClick={() => setCategory("")}>{t("library.all")}</button>
        <button style={chip(category === "none")} onClick={() => setCategory("none")}>{t("library.uncategorized")}</button>
        {categories.map((c) => (
          <button key={c.id} style={chip(category === String(c.id))} onClick={() => setCategory(String(c.id))}>
            {c.name}
          </button>
        ))}
        <div style={{ display: "flex", gap: 6, marginTop: 10 }}>
          <input
            aria-label={t("library.newCategory")}
            value={newCategory}
            onChange={(e) => setNewCategory(e.target.value)}
            placeholder={t("library.newCategory")}
            style={{ ...box, flex: 1, padding: 6 }}
          />
          <button style={chip(false)} onClick={() => void addCategory()}>{t("library.add")}</button>
        </div>
      </aside>

      <main style={{ flex: "3 1 320px", minWidth: 0 }}>
        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8, marginBottom: 12 }}>
          <h1 style={{ fontSize: 20, margin: 0 }}>{t("library.title")}</h1>
          <div style={{ display: "flex", gap: 8, alignItems: "center" }}>
            <select aria-label={t("library.sort")} value={sort} onChange={(e) => setSort(e.target.value)} style={{ ...box, padding: 6 }}>
              <option value="added">{t("library.sortAdded")}</option>
              <option value="title">{t("library.sortTitle")}</option>
            </select>
            <Link to="/history" style={{ color: "#7fb2ff" }}>{t("library.history")}</Link>
          </div>
        </div>

        {loading && <p>{t("common.loading")}</p>}
        {error && <p role="alert" style={{ color: "#ff8a80" }}>{error}</p>}
        {!loading && !error && entries.length === 0 && <p style={{ opacity: 0.7 }}>{t("library.empty")}</p>}

        {!loading && !error && entries.map((e) => (
          <article key={e.id} style={{ ...box, display: "flex", gap: 12, marginBottom: 8 }}>
            {e.coverUrl && <img src={e.coverUrl} alt="" style={{ width: 56, height: 80, objectFit: "cover", borderRadius: 6 }} />}
            <div style={{ flex: 1, minWidth: 0 }}>
              <div style={{ fontWeight: 600 }}>{e.title ?? t("library.anilistFallback", { id: e.anilistId ?? "" })}</div>
              <div style={{ opacity: 0.7, fontSize: 13 }}>
                {t("library.chaptersRead", { n: e.chaptersRead })}{e.category ? ` · ${e.category.name}` : ""}
              </div>
              <div style={{ display: "flex", gap: 8, marginTop: 8 }}>
                <select aria-label={t("library.status")} value={e.status} onChange={(ev) => void setStatus(e.id, ev.target.value)} style={{ ...box, padding: 4 }}>
                  <option value="reading">{t("library.status.reading")}</option>
                  <option value="completed">{t("library.status.completed")}</option>
                  <option value="plan_to_read">{t("library.status.plan_to_read")}</option>
                  <option value="on_hold">{t("library.status.on_hold")}</option>
                  <option value="dropped">{t("library.status.dropped")}</option>
                </select>
                <button style={chip(false)} onClick={() => void remove(e.id)}>{t("common.remove")}</button>
              </div>
            </div>
          </article>
        ))}
      </main>
    </div>
  );
}

function chip(active: boolean): React.CSSProperties {
  return {
    display: "block",
    width: "100%",
    textAlign: "start",
    margin: "2px 0",
    padding: "6px 8px",
    borderRadius: 8,
    border: "none",
    cursor: "pointer",
    background: active ? "#2b4a7a" : "#1c2026",
    color: "#e6e6e6",
  };
}

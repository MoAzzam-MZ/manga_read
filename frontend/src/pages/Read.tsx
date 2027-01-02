import { useCallback, useEffect, useRef, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { request, saveProgress } from "../lib/api";
import { useI18n } from "../lib/i18n";
import { getSettings } from "../lib/settings";

type PageRef = { index: number; url: string };
type ChapterProgress = { chapterId: number; workId?: number; pageIndex: number; completed: boolean };
type Chapter = { id: string; workId: string; number: number; title: string };
type TranslationBox = { x: number; y: number; w: number; h: number; text: string };
type Translation = { boxes: TranslationBox[]; sourceLang: string; skipped: boolean; cached: boolean };

const SAVE_DELAY_MS = 1000;

function fitStyle(mode: string): React.CSSProperties {
  if (mode === "width") return { width: "100%" };
  if (mode === "contain") return { maxHeight: "100%", objectFit: "contain" };
  return { maxHeight: "100%", objectFit: "cover" };
}

function etagKey(sourceId: string, chapterId: string, index: number) {
  return `etag:${sourceId}:${chapterId}:${index}`;
}
function readEtag(key: string): string | null {
  try {
    return sessionStorage.getItem(key);
  } catch {
    return null;
  }
}
function writeEtag(key: string, value: string) {
  try {
    sessionStorage.setItem(key, value);
  } catch {
    // storage unavailable (private mode) — conditional requests just won't be sent
  }
}

export default function Read() {
  const { sourceId = "", chapterId = "" } = useParams();
  const navigate = useNavigate();
  const { t } = useI18n();
  // Read the cached settings synchronously so the first paint has the right direction/fit.
  const [fitMode] = useState(() => getSettings().fitMode);

  const [pages, setPages] = useState<PageRef[]>([]);
  const [index, setIndex] = useState(0);
  const [chapters, setChapters] = useState<Chapter[]>([]);
  const [mode, setMode] = useState<"paged" | "strip">("paged");
  const [direction, setDirection] = useState<"LTR" | "RTL">(() => getSettings().readingDirection);
  const [completed, setCompleted] = useState(false);
  const [urls, setUrls] = useState<Record<number, string>>({});
  const [translate, setTranslate] = useState(false);
  const [translations, setTranslations] = useState<Record<number, Translation>>({});

  const loading = useRef(new Set<number>());
  const touchX = useRef<number | null>(null);
  const latest = useRef({ index: 0, completed: false, loaded: false, pageCount: 0 });
  const savedRef = useRef<string>("");
  const blobUrls = useRef<string[]>([]);
  const generation = useRef(0);
  latest.current.index = index;
  latest.current.completed = completed;
  latest.current.pageCount = pages.length;

  const revokeAllBlobs = useCallback(() => {
    if (typeof URL.revokeObjectURL === "function") {
      for (const u of blobUrls.current) {
        URL.revokeObjectURL(u);
      }
    }
    blobUrls.current = [];
  }, []);

  const pageUrl = useCallback(
    (i: number) => `/api/v1/sources/${sourceId}/chapters/${chapterId}/pages/${i}`,
    [sourceId, chapterId]
  );

  const loadPage = useCallback(
    async (i: number) => {
      if (i < 0) return;
      if (loading.current.has(i)) return;
      const gen = generation.current;
      loading.current.add(i);
      const key = etagKey(sourceId, chapterId, i);
      const etag = readEtag(key);
      try {
        const res = await fetch(pageUrl(i), {
          credentials: "include",
          headers: etag ? { "If-None-Match": etag } : {},
        });
        if (gen !== generation.current) return;
        if (res.status === 304) {
          // Cached bytes are still valid; fall back to the URL so the browser
          // serves them from its own HTTP cache.
          setUrls((m) => ({ ...m, [i]: m[i] ?? pageUrl(i) }));
          return;
        }
        if (!res.ok) return;
        const nextEtag = res.headers.get("ETag");
        if (nextEtag) writeEtag(key, nextEtag);
        const blob = await res.blob();
        if (gen !== generation.current) return;
        let src = pageUrl(i);
        if (typeof URL.createObjectURL === "function") {
          src = URL.createObjectURL(blob);
          blobUrls.current.push(src);
        }
        setUrls((m) => {
          const prev = m[i];
          if (prev && prev !== src && prev.startsWith("blob:") && typeof URL.revokeObjectURL === "function") {
            URL.revokeObjectURL(prev);
            blobUrls.current = blobUrls.current.filter((u) => u !== prev);
          }
          return { ...m, [i]: src };
        });
      } catch {
        // page load failures leave the page as a placeholder; navigation still works
      } finally {
        if (gen === generation.current) {
          loading.current.delete(i);
        }
      }
    },
    [sourceId, chapterId, pageUrl]
  );

  // Reset state and revoke blob URLs on chapter transition / unmount.
  useEffect(() => {
    generation.current += 1;
    loading.current.clear();
    revokeAllBlobs();
    setPages([]);
    setIndex(0);
    setCompleted(false);
    setChapters([]);
    setUrls({});
    setTranslations({});
    savedRef.current = "";
    latest.current = { index: 0, completed: false, loaded: false, pageCount: 0 };
    return () => {
      generation.current += 1;
      revokeAllBlobs();
    };
  }, [sourceId, chapterId, revokeAllBlobs]);

  // Load pages, resume at saved progress, and learn the sibling chapters.
  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const [pagesRes, progressRes] = await Promise.all([
          request(`/v1/sources/${sourceId}/chapters/${chapterId}/pages`),
          request(`/v1/progress/chapter/${chapterId}?sourceId=${encodeURIComponent(sourceId)}`),
        ]);
        if (!pagesRes.ok) return;
        const pageList = (await pagesRes.json()) as PageRef[];
        const progress: ChapterProgress = progressRes.ok
          ? await progressRes.json()
          : { chapterId: Number(chapterId), pageIndex: 0, completed: false };
        if (cancelled) return;
        const startIndex = Math.max(
          0,
          Math.min(progress.pageIndex ?? 0, Math.max(pageList.length - 1, 0))
        );
        const startCompleted = Boolean(progress.completed);
        setPages(pageList);
        setCompleted(startCompleted);
        setIndex(startIndex);
        latest.current = {
          index: startIndex,
          completed: startCompleted,
          loaded: true,
          pageCount: pageList.length,
        };
        savedRef.current = `${startIndex}:${startCompleted}`;
        const wid = progress.workId != null ? String(progress.workId) : null;
        if (wid) {
          const chRes = await request(`/v1/sources/${sourceId}/works/${wid}/chapters`);
          if (chRes.ok && !cancelled) setChapters((await chRes.json()) as Chapter[]);
        }
      } catch {
        // leave reader empty; errors surface as a missing page
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [sourceId, chapterId]);

  // Preload the current page plus the next two (all pages in strip mode).
  useEffect(() => {
    if (pages.length === 0) return;
    if (mode === "strip") {
      pages.forEach((p) => void loadPage(p.index));
    } else {
      for (let i = index; i <= index + 2; i++) {
        if (i < pages.length) void loadPage(i);
      }
    }
  }, [pages, index, mode, loadPage]);

  // Only the page on screen is translated, and only while the toggle is on.
  useEffect(() => {
    if (!translate || !pages[index] || translations[index]) return;
    let cancelled = false;
    (async () => {
      try {
        const res = await request(
          `/v1/sources/${sourceId}/chapters/${chapterId}/pages/${index}/translation`
        );
        if (!res.ok) return;
        const data = (await res.json()) as Translation;
        if (!cancelled) setTranslations((m) => ({ ...m, [index]: data }));
      } catch {
        // no overlay for this page; the original image stays readable
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [translate, pages, index, translations, sourceId, chapterId]);

  // Debounced save (~1s) whenever the reading position changes.
  useEffect(() => {
    if (!latest.current.loaded || pages.length === 0) return;
    const signature = `${index}:${completed}`;
    if (savedRef.current === signature) return;
    const timer = window.setTimeout(() => {
      savedRef.current = signature;
      void saveProgress(sourceId, chapterId, index, completed);
    }, SAVE_DELAY_MS);
    return () => window.clearTimeout(timer);
  }, [sourceId, chapterId, index, completed, pages.length]);

  // Flush on unload (and unmount) only after initial load completed.
  useEffect(() => {
    const flush = () => {
      const { index: i, completed: c, loaded, pageCount } = latest.current;
      if (!loaded || pageCount === 0) return;
      const signature = `${i}:${c}`;
      if (savedRef.current === signature) return;
      savedRef.current = signature;
      void saveProgress(sourceId, chapterId, i, c);
    };
    window.addEventListener("beforeunload", flush);
    return () => {
      window.removeEventListener("beforeunload", flush);
      flush();
    };
  }, [sourceId, chapterId]);

  const nextChapter = (() => {
    const pos = chapters.findIndex((c) => c.id === chapterId);
    return pos >= 0 && pos + 1 < chapters.length ? chapters[pos + 1] : null;
  })();
  const nextChapterRef = useRef<Chapter | null>(null);
  nextChapterRef.current = nextChapter;

  const goNext = useCallback(() => {
    const { index: cur, pageCount } = latest.current;
    if (pageCount === 0) return;
    if (cur < pageCount - 1) {
      latest.current.index = cur + 1;
      setIndex(cur + 1);
      return;
    }
    latest.current.completed = true;
    setCompleted(true);
    savedRef.current = "";
    void saveProgress(sourceId, chapterId, cur, true);
    if (nextChapterRef.current) {
      navigate(`/read/${sourceId}/${nextChapterRef.current.id}`);
    }
  }, [navigate, sourceId, chapterId]);

  const goPrev = useCallback(() => {
    const { index: cur } = latest.current;
    if (cur > 0) {
      latest.current.index = cur - 1;
      setIndex(cur - 1);
    }
  }, []);

  // Keyboard: arrows follow reading direction, space advances.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "ArrowRight") {
        e.preventDefault();
        direction === "RTL" ? goPrev() : goNext();
      } else if (e.key === "ArrowLeft") {
        e.preventDefault();
        direction === "RTL" ? goNext() : goPrev();
      } else if (e.key === " ") {
        e.preventDefault();
        goNext();
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [direction, goNext, goPrev]);

  const onTouchStart = (e: React.TouchEvent) => {
    touchX.current = e.touches[0]?.clientX ?? null;
  };
  const onTouchEnd = (e: React.TouchEvent) => {
    if (touchX.current === null) return;
    const dx = (e.changedTouches[0]?.clientX ?? touchX.current) - touchX.current;
    touchX.current = null;
    if (Math.abs(dx) < 40) return;
    const forward = direction === "RTL" ? dx > 0 : dx < 0;
    if (forward) goNext();
    else goPrev();
  };

  return (
    <div
      data-testid="page-read"
      dir={direction === "RTL" ? "rtl" : "ltr"}
      onTouchStart={onTouchStart}
      onTouchEnd={onTouchEnd}
      style={{ display: "flex", flexDirection: "column", height: "100%" }}
    >
      <div data-testid="reader-toolbar">
        <button type="button" onClick={() => setMode(mode === "paged" ? "strip" : "paged")}>
          {mode === "paged" ? t("read.strip") : t("read.paged")}
        </button>
        <button type="button" onClick={() => setDirection(direction === "LTR" ? "RTL" : "LTR")}>
          {direction}
        </button>
        <span data-testid="reader-index">{index}</span>
        <span data-testid="reader-total">{pages.length}</span>
        <button type="button" onClick={goPrev} disabled={index === 0}>
          {t("read.previous")}
        </button>
        <button type="button" onClick={goNext}>
          {t("read.next")}
        </button>
        <button
          type="button"
          data-testid="translate-toggle"
          onClick={() => setTranslate((v) => !v)}
        >
          {translate ? t("read.stopTranslate") : t("read.translate")}
        </button>
        {translate && translations[index]?.skipped && (
          <span data-testid="translation-skipped">{t("read.alreadyArabic")}</span>
        )}
      </div>

      {mode === "paged" ? (
        <div data-testid="reader-paged">
          {pages[index] && (
            <div
              style={{
                position: "relative",
                display: "inline-block",
                containerType: "size",
              } as React.CSSProperties}
            >
              <img
                key={index}
                data-testid={`reader-page-${index}`}
                src={urls[index] ?? pageUrl(index)}
                alt={t("read.pageAlt", { n: index + 1 })}
                style={{ maxWidth: "100%", display: "block", ...fitStyle(fitMode) }}
              />
              {translate &&
                (translations[index]?.boxes ?? []).map((box, i) => (
                  <span
                    key={i}
                    data-testid="translation-box"
                    lang="ar"
                    dir="rtl"
                    style={{
                      position: "absolute",
                      left: `${box.x / 10}%`,
                      top: `${box.y / 10}%`,
                      width: `${box.w / 10}%`,
                      height: `${box.h / 10}%`,
                      fontSize: `${box.h * 0.032}cqh`,
                      background: "#fff",
                      color: "#111",
                      display: "flex",
                      alignItems: "center",
                      justifyContent: "center",
                      textAlign: "center",
                      lineHeight: 1.1,
                      overflow: "hidden",
                      boxSizing: "border-box",
                      padding: "1%",
                    }}
                  >
                    {box.text}
                  </span>
                ))}
            </div>
          )}
        </div>
      ) : (
        <div data-testid="reader-strip" style={{ overflow: "auto" }}>
          {pages.map((p) => (
            <img
              key={p.index}
              data-testid={`reader-page-${p.index}`}
              src={urls[p.index] ?? pageUrl(p.index)}
              alt={t("read.pageAlt", { n: p.index + 1 })}
              style={{ display: "block", width: "100%" }}
            />
          ))}
        </div>
      )}
    </div>
  );
}

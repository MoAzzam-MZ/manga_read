import { describe, expect, it, beforeEach, afterEach, vi } from "vitest";
import { render, screen, fireEvent, waitFor, cleanup } from "@testing-library/react";
import { MemoryRouter, Routes, Route } from "react-router-dom";
import { setupServer } from "msw/node";
import { http, HttpResponse } from "msw";
import Read from "./Read";

const PAGES = [
  { index: 0, url: "/chapters/9/pages/0" },
  { index: 1, url: "/chapters/9/pages/1" },
  { index: 2, url: "/chapters/9/pages/2" },
  { index: 3, url: "/chapters/9/pages/3" },
  { index: 4, url: "/chapters/9/pages/4" },
];

const PNG = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

function handlers(progressState: { pageIndex: number; completed: boolean }) {
  return [
    http.get("/api/v1/sources/local/chapters/9/pages", () => HttpResponse.json(PAGES)),
    http.get("/api/v1/progress/chapter/9", () =>
      HttpResponse.json({ chapterId: 9, workId: 5, ...progressState })
    ),
    http.get("/api/v1/sources/local/works/5/chapters", () =>
      HttpResponse.json([
        { id: "9", workId: "5", number: 1, title: "Ch 1" },
        { id: "10", workId: "5", number: 2, title: "Ch 2" },
      ])
    ),
    http.get("/api/v1/sources/local/chapters/9/pages/:index", () =>
      new HttpResponse(PNG, {
        status: 200,
        headers: { "Content-Type": "image/png", ETag: '"etag-9"' },
      })
    ),
    http.put("/api/v1/progress/local/9", async ({ request }) => {
      const body = (await request.json()) as { pageIndex: number; completed: boolean };
      progressState.pageIndex = body.pageIndex;
      progressState.completed = body.completed;
      return HttpResponse.json({ chapterId: 9, ...body });
    }),
  ];
}

const server = setupServer();

function renderReader() {
  return render(
    <MemoryRouter initialEntries={["/read/local/9"]}>
      <Routes>
        <Route path="/read/:sourceId/:chapterId" element={<Read />} />
      </Routes>
    </MemoryRouter>
  );
}

describe("Read", () => {
  beforeEach(() => {
    sessionStorage.clear();
    server.listen();
  });

  afterEach(() => {
    cleanup();
    server.resetHandlers();
    server.close();
    vi.restoreAllMocks();
    sessionStorage.clear();
  });

  it("renders the first page of the chapter", async () => {
    server.use(...handlers({ pageIndex: 0, completed: false }));
    renderReader();

    expect(await screen.findByTestId("page-read")).toBeTruthy();
    expect(await screen.findByTestId("reader-page-0")).toBeTruthy();
    expect(screen.getByTestId("reader-total").textContent).toBe("5");
    expect(screen.getByTestId("reader-index").textContent).toBe("0");
  });

  it("navigates pages with keyboard arrows and space", async () => {
    server.use(...handlers({ pageIndex: 0, completed: false }));
    renderReader();
    await screen.findByTestId("reader-page-0");
    await waitFor(() => expect(screen.getByTestId("reader-total").textContent).toBe("5"));
    await new Promise((r) => setTimeout(r, 20));

    fireEvent.keyDown(window, { key: "ArrowRight" });
    await waitFor(() => expect(screen.getByTestId("reader-index").textContent).toBe("1"));

    fireEvent.keyDown(window, { key: " " });
    await waitFor(() => expect(screen.getByTestId("reader-index").textContent).toBe("2"));

    fireEvent.keyDown(window, { key: "ArrowLeft" });
    await waitFor(() => expect(screen.getByTestId("reader-index").textContent).toBe("1"));
  });

  it("saves progress with a debounced PUT", async () => {
    const progress = { pageIndex: 0, completed: false };
    const puts: Array<{ pageIndex: number; completed: boolean }> = [];
    server.use(
      http.put("/api/v1/progress/local/9", async ({ request }) => {
        const body = (await request.json()) as { pageIndex: number; completed: boolean };
        puts.push(body);
        progress.pageIndex = body.pageIndex;
        return HttpResponse.json({ chapterId: 9, ...body });
      }),
      ...handlers(progress)
    );
    renderReader();
    await screen.findByTestId("reader-page-0");

    await waitFor(() => expect(screen.getByTestId("reader-total").textContent).toBe("5"));
    fireEvent.keyDown(window, { key: "ArrowRight" });
    await waitFor(() => expect(screen.getByTestId("reader-index").textContent).toBe("1"), {
      timeout: 3000,
    });

    // Not saved immediately: the write is debounced.
    expect(puts).toHaveLength(0);

    await waitFor(() => expect(puts).toHaveLength(1), { timeout: 4000 });
    expect(puts[0]).toEqual({ pageIndex: 1, completed: false });
  });

  it("resumes at the last-read page and persists across reloads", async () => {
    const progress = { pageIndex: 0, completed: false };
    server.use(...handlers(progress));

    const first = renderReader();
    await screen.findByTestId("reader-page-0");

    fireEvent.keyDown(window, { key: "ArrowRight" });
    fireEvent.keyDown(window, { key: "ArrowRight" });
    fireEvent.keyDown(window, { key: "ArrowRight" });
    await waitFor(() => expect(screen.getByTestId("reader-index").textContent).toBe("3"));
    await waitFor(() => expect(progress.pageIndex).toBe(3), { timeout: 2500 });

    // simulate reload: fresh mount reads saved progress back from the server
    first.unmount();
    renderReader();
    await waitFor(() =>
      expect(screen.getByTestId("reader-index").textContent).toBe("3")
    );
    expect(await screen.findByTestId("reader-page-3")).toBeTruthy();
  });

  it("toggles long-strip mode and RTL direction", async () => {
    server.use(...handlers({ pageIndex: 0, completed: false }));
    renderReader();
    await screen.findByTestId("reader-page-0");

    fireEvent.click(screen.getByRole("button", { name: "Long strip" }));
    expect(await screen.findByTestId("reader-strip")).toBeTruthy();
    expect(screen.getByTestId("reader-page-4")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "LTR" }));
    expect(screen.getByTestId("page-read").getAttribute("dir")).toBe("rtl");
    // in RTL the left arrow advances
    fireEvent.keyDown(window, { key: "ArrowLeft" });
    await waitFor(() => expect(screen.getByTestId("reader-index").textContent).toBe("1"));
  });

  it("flushes unsaved progress on beforeunload", async () => {
    const progress = { pageIndex: 0, completed: false };
    const puts: Array<{ pageIndex: number; completed: boolean }> = [];
    server.use(
      http.put("/api/v1/progress/local/9", async ({ request }) => {
        const body = (await request.json()) as { pageIndex: number; completed: boolean };
        puts.push(body);
        progress.pageIndex = body.pageIndex;
        return HttpResponse.json({ chapterId: 9, ...body });
      }),
      ...handlers(progress)
    );
    renderReader();
    await screen.findByTestId("reader-page-0");
    await waitFor(() => expect(screen.getByTestId("reader-total").textContent).toBe("5"));
    await new Promise((r) => setTimeout(r, 20));

    fireEvent.keyDown(window, { key: "ArrowRight" });
    await waitFor(() => expect(screen.getByTestId("reader-index").textContent).toBe("1"));
    expect(puts).toHaveLength(0);

    window.dispatchEvent(new Event("beforeunload"));
    await waitFor(() => expect(puts).toHaveLength(1));
    expect(puts[0]).toEqual({ pageIndex: 1, completed: false });
  });

  it("does not flush progress on unmount before initial load completes", async () => {
    const puts: Array<{ pageIndex: number; completed: boolean }> = [];
    let releasePages!: () => void;
    server.use(
      http.get("/api/v1/sources/local/chapters/9/pages", async () => {
        await new Promise<void>((resolve) => {
          releasePages = resolve;
        });
        return HttpResponse.json(PAGES);
      }),
      http.put("/api/v1/progress/local/9", async ({ request }) => {
        puts.push((await request.json()) as { pageIndex: number; completed: boolean });
        return HttpResponse.json({ chapterId: 9, pageIndex: 0, completed: false });
      }),
      ...handlers({ pageIndex: 0, completed: false })
    );

    const view = renderReader();
    view.unmount();
    releasePages?.();
    await new Promise((r) => setTimeout(r, 50));

    expect(puts).toHaveLength(0);
  });

  it("preloads the current page and next two pages", async () => {
    const requested: string[] = [];
    server.use(
      http.get("/api/v1/sources/local/chapters/9/pages/:index", ({ params }) => {
        requested.push(String(params.index));
        return new HttpResponse(PNG, {
          status: 200,
          headers: { "Content-Type": "image/png" },
        });
      }),
      ...handlers({ pageIndex: 0, completed: false })
    );

    renderReader();
    await screen.findByTestId("reader-page-0");

    await waitFor(() => {
      expect(requested).toContain("0");
      expect(requested).toContain("1");
      expect(requested).toContain("2");
    });
    expect(requested).not.toContain("3");
    expect(requested).not.toContain("4");
  });

  it("navigates to next chapter on completion, resets state, and revokes blob URLs", async () => {
    let createdCount = 0;
    const revoked: string[] = [];
    const origCreate = URL.createObjectURL;
    const origRevoke = URL.revokeObjectURL;
    URL.createObjectURL = vi.fn(() => `blob:test-${++createdCount}`);
    URL.revokeObjectURL = vi.fn((url: string) => {
      revoked.push(url);
    });

    try {
      server.use(
        http.get("/api/v1/sources/local/chapters/10/pages", () =>
          HttpResponse.json([{ index: 0, url: "/chapters/10/pages/0" }])
        ),
        http.get("/api/v1/progress/chapter/10", () =>
          HttpResponse.json({ chapterId: 10, workId: 5, pageIndex: 0, completed: false })
        ),
        http.get("/api/v1/sources/local/chapters/10/pages/:index", () =>
          new HttpResponse(PNG, {
            status: 200,
            headers: { "Content-Type": "image/png" },
          })
        ),
        http.put("/api/v1/progress/local/10", async ({ request }) => {
          const body = (await request.json()) as { pageIndex: number; completed: boolean };
          return HttpResponse.json({ chapterId: 10, ...body });
        }),
        ...handlers({ pageIndex: 4, completed: false })
      );

      renderReader();
      await screen.findByTestId("reader-page-4");
      expect(screen.getByTestId("reader-index").textContent).toBe("4");
      await waitFor(() => expect(createdCount).toBeGreaterThanOrEqual(1));

      fireEvent.keyDown(window, { key: "ArrowRight" });

      await waitFor(() => expect(screen.getByTestId("reader-total").textContent).toBe("1"));
      expect(screen.getByTestId("reader-index").textContent).toBe("0");
      expect(await screen.findByTestId("reader-page-0")).toBeTruthy();
      expect(revoked.length).toBeGreaterThanOrEqual(1);
    } finally {
      URL.createObjectURL = origCreate;
      URL.revokeObjectURL = origRevoke;
    }
  });

  it("sends If-None-Match from cached ETag and handles 304 safely", async () => {
    const receivedHeaders: Array<string | null> = [];
    sessionStorage.setItem("etag:local:9:0", '"cached-etag-0"');
    server.use(
      http.get("/api/v1/sources/local/chapters/9/pages/:index", ({ params, request }) => {
        if (params.index === "0") {
          receivedHeaders.push(request.headers.get("If-None-Match"));
          return new HttpResponse(null, { status: 304 });
        }
        return new HttpResponse(PNG, {
          status: 200,
          headers: { "Content-Type": "image/png", ETag: '"etag-other"' },
        });
      }),
      ...handlers({ pageIndex: 0, completed: false })
    );

    renderReader();
    const img = (await screen.findByTestId("reader-page-0")) as HTMLImageElement;

    await waitFor(() => expect(receivedHeaders).toContain('"cached-etag-0"'));
    expect(img.getAttribute("src")).toBe("/api/v1/sources/local/chapters/9/pages/0");
  });

  it("overlays the Arabic boxes only after the translate toggle is on", async () => {
    server.use(
      http.get("/api/v1/sources/local/chapters/9/pages/0/translation", () =>
        HttpResponse.json({
          boxes: [{ x: 100, y: 200, w: 300, h: 100, text: "أهلاً" }],
          sourceLang: "en",
          skipped: false,
          cached: false,
        })
      ),
      ...handlers({ pageIndex: 0, completed: false })
    );
    renderReader();
    await screen.findByTestId("reader-page-0");
    await waitFor(() => expect(screen.getByTestId("reader-total").textContent).toBe("5"));
    expect(screen.queryByTestId("translation-box")).toBeNull();

    fireEvent.click(screen.getByTestId("translate-toggle"));
    const box = await screen.findByTestId("translation-box");
    expect(box.textContent).toBe("أهلاً");
  });
});

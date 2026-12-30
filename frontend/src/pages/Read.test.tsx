import { describe, expect, it, beforeEach, afterEach } from "vitest";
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
    server.listen();
  });

  afterEach(() => {
    cleanup();
    server.resetHandlers();
    server.close();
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
});

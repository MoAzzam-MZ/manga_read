import { describe, expect, it, beforeEach, afterEach } from "vitest";
import { render, screen, waitFor, cleanup, fireEvent } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { setupServer } from "msw/node";
import { http, HttpResponse } from "msw";
import History from "./History";

const ITEMS = [
  {
    id: 1,
    workId: 5,
    sourceId: "local",
    workTitle: "Series A",
    chapterId: 9,
    chapterNumber: 1,
    chapterTitle: "Ch 1",
    readAt: "2026-01-01T12:00:00Z",
  },
];

const server = setupServer();

describe("History", () => {
  beforeEach(() => server.listen());
  afterEach(() => {
    cleanup();
    server.close();
  });

  it("renders newest-first entries", async () => {
    server.use(
      http.get("/api/v1/history", () =>
        HttpResponse.json({ content: ITEMS, page: 0, size: 20, total: 1 })
      )
    );
    render(<MemoryRouter><History /></MemoryRouter>);
    expect(await screen.findByText("Series A")).toBeTruthy();
    expect(screen.getByText(/Ch 1/)).toBeTruthy();
  });

  it("shows the empty state", async () => {
    server.use(
      http.get("/api/v1/history", () =>
        HttpResponse.json({ content: [], page: 0, size: 20, total: 0 })
      )
    );
    render(<MemoryRouter><History /></MemoryRouter>);
    expect(await screen.findByText("No chapters read yet.")).toBeTruthy();
  });

  it("shows an error when the request fails", async () => {
    server.use(http.get("/api/v1/history", () => new HttpResponse(null, { status: 500 })));
    render(<MemoryRouter><History /></MemoryRouter>);
    expect(await screen.findByRole("alert")).toBeTruthy();
  });

  it("deletes an entry", async () => {
    let deleted = false;
    server.use(
      http.get("/api/v1/history", () =>
        HttpResponse.json({ content: deleted ? [] : ITEMS, page: 0, size: 20, total: deleted ? 0 : 1 })
      ),
      http.delete("/api/v1/history/1", () => {
        deleted = true;
        return new HttpResponse(null, { status: 204 });
      })
    );
    render(<MemoryRouter><History /></MemoryRouter>);
    fireEvent.click(await screen.findByRole("button", { name: "Remove" }));
    await waitFor(() => expect(screen.queryByText("Series A")).toBeNull());
  });
});

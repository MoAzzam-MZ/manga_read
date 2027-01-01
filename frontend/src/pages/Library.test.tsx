import { describe, expect, it, beforeEach, afterEach } from "vitest";
import { render, screen, waitFor, cleanup, fireEvent } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { setupServer } from "msw/node";
import { http, HttpResponse } from "msw";
import Library from "./Library";

const ENTRIES = [
  {
    id: 1,
    workId: 5,
    sourceId: "local",
    title: "Series A",
    coverUrl: null,
    anilistId: null,
    status: "reading",
    category: { id: 1, name: "Favs" },
    chaptersRead: 3,
  },
  {
    id: 2,
    workId: 6,
    sourceId: "local",
    title: "Series B",
    coverUrl: null,
    anilistId: null,
    status: "reading",
    category: null,
    chaptersRead: 0,
  },
];

const CATEGORIES = [{ id: 1, name: "Favs" }];

function page(content: unknown[]) {
  return HttpResponse.json({ content, page: 0, size: 20, total: content.length });
}

const server = setupServer();

describe("Library", () => {
  beforeEach(() => server.listen());
  afterEach(() => {
    cleanup();
    server.close();
  });

  it("renders entries from the API", async () => {
    server.use(
      http.get("/api/v1/library", () => page(ENTRIES)),
      http.get("/api/v1/categories", () => HttpResponse.json(CATEGORIES)),
    );
    render(<MemoryRouter><Library /></MemoryRouter>);
    expect(await screen.findByText("Series A")).toBeTruthy();
    expect(screen.getByText("Series B")).toBeTruthy();
    expect(screen.getByText(/3 chapters read/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Favs" })).toBeTruthy();
  });

  it("shows the empty state", async () => {
    server.use(
      http.get("/api/v1/library", () => page([])),
      http.get("/api/v1/categories", () => HttpResponse.json([])),
    );
    render(<MemoryRouter><Library /></MemoryRouter>);
    expect(await screen.findByText("Nothing in the library yet.")).toBeTruthy();
  });

  it("shows an error when the library request fails", async () => {
    server.use(
      http.get("/api/v1/library", () => new HttpResponse(null, { status: 500 })),
      http.get("/api/v1/categories", () => HttpResponse.json([])),
    );
    render(<MemoryRouter><Library /></MemoryRouter>);
    expect(await screen.findByRole("alert")).toBeTruthy();
  });

  it("filters by category through the sidebar", async () => {
    let seen = "";
    server.use(
      http.get("/api/v1/library", ({ request }) => {
        seen = new URL(request.url).search;
        return page(ENTRIES);
      }),
      http.get("/api/v1/categories", () => HttpResponse.json(CATEGORIES)),
    );
    render(<MemoryRouter><Library /></MemoryRouter>);
    fireEvent.click(await screen.findByRole("button", { name: "Favs" }));
    await waitFor(() => expect(seen).toContain("category=1"));
  });

  it("removes an entry", async () => {
    let deleted = false;
    server.use(
      http.get("/api/v1/library", () => page(deleted ? [ENTRIES[1]] : ENTRIES)),
      http.get("/api/v1/categories", () => HttpResponse.json(CATEGORIES)),
      http.delete("/api/v1/library/1", () => {
        deleted = true;
        return new HttpResponse(null, { status: 204 });
      }),
    );
    render(<MemoryRouter><Library /></MemoryRouter>);
    fireEvent.click((await screen.findAllByRole("button", { name: "Remove" }))[0]);
    await waitFor(() => expect(screen.queryByText("Series A")).toBeNull());
  });
});

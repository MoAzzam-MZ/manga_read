import { describe, expect, it, beforeEach, afterEach } from "vitest";
import { render, screen, waitFor, cleanup, fireEvent } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { setupServer } from "msw/node";
import { http, HttpResponse } from "msw";
import Search from "./Search";

const RESPONSE = {
  query: "one",
  page: 0,
  size: 20,
  groups: [
    {
      sourceId: "local",
      kind: "source",
      type: "local",
      items: [{ id: "7", title: "Local One", coverUrl: null, isAdult: null }],
      total: 1,
    },
    {
      sourceId: "anilist",
      kind: "metadata",
      type: "anilist",
      items: [{ id: "42", title: "Ani One", coverUrl: null, isAdult: true }],
      total: 1,
    },
  ],
  errors: [],
};

const server = setupServer();

async function run(query: string, body: object, status = 200) {
  server.use(http.get("/api/v1/search", ({ request }) => {
    expect(new URL(request.url).searchParams.get("q")).toBe(query);
    return HttpResponse.json(body, { status });
  }));
  render(<MemoryRouter><Search /></MemoryRouter>);
  fireEvent.change(screen.getByLabelText("Search manga…"), { target: { value: query } });
  fireEvent.click(screen.getByRole("button", { name: "Search" }));
}

describe("Search", () => {
  beforeEach(() => server.listen());
  afterEach(() => {
    cleanup();
    server.resetHandlers();
    server.close();
  });

  it("groups results, builds dynamic tabs, and links items by kind", async () => {
    await run("one", RESPONSE);
    const local = await screen.findByText("Local One");
    expect(local.closest("a")?.getAttribute("href")).toBe("/work/local/7");
    const ani = screen.getByText("Ani One");
    expect(ani.closest("a")?.getAttribute("href")).toBe("/meta/42");
    expect(screen.getByRole("tab", { name: "All" })).toBeTruthy();
    expect(screen.getByRole("tab", { name: "Local" })).toBeTruthy();
    expect(screen.getByRole("tab", { name: "AniList" })).toBeTruthy();

    fireEvent.click(screen.getByRole("tab", { name: "AniList" }));
    await waitFor(() => expect(screen.queryByText("Local One")).toBeNull());
    expect(screen.getByText("Ani One")).toBeTruthy();
  });

  it("shows a partial-failure banner with source id and detail", async () => {
    await run("one", {
      ...RESPONSE,
      errors: [{ sourceId: "archive", error: { status: 504, detail: "Source timed out after 5000 ms" } }],
    });
    const banner = await screen.findByTestId("search-errors");
    expect(banner.textContent).toContain("Some sources failed:");
    expect(banner.textContent).toContain("archive");
    expect(banner.textContent).toContain("Source timed out after 5000 ms");
    expect(screen.getByText("Local One")).toBeTruthy();
  });

  it("shows the empty state when every group is empty", async () => {
    await run("zzz", {
      query: "zzz",
      page: 0,
      size: 20,
      groups: [{ ...RESPONSE.groups[0], items: [], total: 0 }],
      errors: [],
    });
    expect(await screen.findByText("No results.")).toBeTruthy();
  });

  it("shows the error state when the request fails", async () => {
    await run("one", { detail: "boom" }, 500);
    expect(await screen.findByText("Search failed.")).toBeTruthy();
  });
});

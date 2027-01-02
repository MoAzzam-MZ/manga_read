import { describe, expect, it, beforeEach, afterEach } from "vitest";
import { render, screen, waitFor, cleanup, fireEvent } from "@testing-library/react";
import { setupServer } from "msw/node";
import { http, HttpResponse } from "msw";
import Settings from "./Settings";
import { I18nProvider } from "../lib/i18n";

const server = setupServer();

function renderSettings() {
  return render(<I18nProvider><Settings /></I18nProvider>);
}

describe("Settings", () => {
  beforeEach(() => {
    localStorage.clear();
    document.documentElement.dir = "ltr";
    server.listen();
  });
  afterEach(() => {
    cleanup();
    server.resetHandlers();
    server.close();
    localStorage.clear();
  });

  it("loads settings and PUTs changes immediately", async () => {
    const puts: unknown[] = [];
    server.use(
      http.get("/api/v1/settings", () =>
        HttpResponse.json({ readingDirection: "LTR", fitMode: "width", theme: "dark" }),
      ),
      http.put("/api/v1/settings", async ({ request }) => {
        const body = await request.json();
        puts.push(body);
        return HttpResponse.json(body);
      }),
    );
    renderSettings();
    const direction = (await screen.findByLabelText("Reading direction")) as HTMLSelectElement;
    await waitFor(() => expect(direction.value).toBe("LTR"));
    expect((screen.getByLabelText("Page fit") as HTMLSelectElement).value).toBe("width");

    fireEvent.change(direction, { target: { value: "RTL" } });
    await waitFor(() => expect(puts).toEqual([{ readingDirection: "RTL", fitMode: "width", theme: "dark" }]));

    fireEvent.change(screen.getByLabelText("Theme"), { target: { value: "light" } });
    await waitFor(() => expect(document.documentElement.dataset.theme).toBe("light"));
    await waitFor(() =>
      expect(puts[1]).toEqual({ readingDirection: "RTL", fitMode: "width", theme: "light" }),
    );
  });

  it("shows the load error with a retry", async () => {
    server.use(http.get("/api/v1/settings", () => new HttpResponse(null, { status: 500 })));
    renderSettings();
    expect(await screen.findByText("Could not load settings.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Retry" })).toBeTruthy();
  });

  it("switching to Arabic sets document dir=rtl and translates the page", async () => {
    server.use(http.get("/api/v1/settings", () =>
      HttpResponse.json({ readingDirection: "LTR", fitMode: "cover", theme: "dark" }),
    ));
    renderSettings();
    await screen.findByLabelText("Language");
    fireEvent.change(screen.getByLabelText("Language"), { target: { value: "ar" } });
    await waitFor(() => expect(document.documentElement.dir).toBe("rtl"));
    expect(document.documentElement.lang).toBe("ar");
    expect(screen.getByText("الإعدادات")).toBeTruthy();
  });
});

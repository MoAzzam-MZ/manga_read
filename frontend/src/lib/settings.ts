import { request } from "./api";

export type ReadingDirection = "LTR" | "RTL";
export type FitMode = "cover" | "contain" | "width";
export type Theme = "dark" | "light";

export type Settings = {
  readingDirection: ReadingDirection;
  fitMode: FitMode;
  theme: Theme;
};

export const DEFAULT_SETTINGS: Settings = { readingDirection: "LTR", fitMode: "cover", theme: "dark" };

// Module-level cache: App loads it once, the reader reads it synchronously.
let current: Settings = DEFAULT_SETTINGS;

export function getSettings(): Settings {
  return current;
}

export function applyTheme(theme: Theme) {
  document.documentElement.dataset.theme = theme;
  document.documentElement.style.colorScheme = theme;
}

export async function loadSettings(): Promise<Settings> {
  try {
    const res = await request("/v1/settings");
    if (res.ok) {
      current = { ...DEFAULT_SETTINGS, ...((await res.json()) as Partial<Settings>) };
      applyTheme(current.theme);
    }
  } catch {
    // keep defaults; the app still works offline of settings
  }
  return current;
}

export async function saveSettings(next: Settings): Promise<boolean> {
  const res = await request("/v1/settings", { method: "PUT", body: JSON.stringify(next) });
  if (!res.ok) return false;
  current = { ...DEFAULT_SETTINGS, ...((await res.json()) as Partial<Settings>) };
  applyTheme(current.theme);
  return true;
}

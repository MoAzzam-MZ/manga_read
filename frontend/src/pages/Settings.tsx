import { useCallback, useEffect, useState } from "react";
import { LanguageSwitcher } from "../components/LanguageSwitcher";
import { request } from "../lib/api";
import { useI18n } from "../lib/i18n";
import { applyTheme, DEFAULT_SETTINGS, Settings as SettingsValue, saveSettings } from "../lib/settings";

const box: React.CSSProperties = { background: "#14161a", color: "#e6e6e6", borderRadius: 10, padding: 8 };

export default function Settings() {
  const { t } = useI18n();
  const [settings, setSettings] = useState<SettingsValue>(DEFAULT_SETTINGS);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [saveError, setSaveError] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const res = await request("/v1/settings");
      if (!res.ok) throw new Error("failed");
      const loaded = { ...DEFAULT_SETTINGS, ...((await res.json()) as Partial<SettingsValue>) };
      setSettings(loaded);
      applyTheme(loaded.theme);
    } catch {
      setError(t("settings.loadError"));
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    void load();
  }, [load]);

  const change = async <K extends keyof SettingsValue>(key: K, value: SettingsValue[K]) => {
    const next = { ...settings, [key]: value };
    setSettings(next);
    setSaveError("");
    if (key === "theme") applyTheme(next.theme); // live, before the PUT lands
    try {
      if (!(await saveSettings(next))) setSaveError(t("settings.saveError"));
    } catch {
      setSaveError(t("settings.saveError"));
    }
  };

  return (
    <div data-testid="page-settings" style={{ padding: 16, background: "#0b0d10", color: "#e6e6e6", minHeight: "100vh" }}>
      <h1 style={{ fontSize: 20, marginTop: 0 }}>{t("settings.title")}</h1>

      {loading && <p>{t("settings.loading")}</p>}
      {error && (
        <div role="alert" style={{ color: "#ff8a80" }}>
          {error}{" "}
          <button onClick={() => void load()} style={{ ...box, borderRadius: 8, border: "none", cursor: "pointer" }}>
            {t("common.retry")}
          </button>
        </div>
      )}

      {!loading && !error && (
        <div style={{ display: "flex", flexDirection: "column", gap: 12, maxWidth: 360 }}>
          <label style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
            {t("settings.readingDirection")}
            <select
              aria-label={t("settings.readingDirection")}
              value={settings.readingDirection}
              onChange={(e) => void change("readingDirection", e.target.value as SettingsValue["readingDirection"])}
              style={box}
            >
              <option value="LTR">{t("settings.direction.LTR")}</option>
              <option value="RTL">{t("settings.direction.RTL")}</option>
            </select>
          </label>

          <label style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
            {t("settings.fitMode")}
            <select
              aria-label={t("settings.fitMode")}
              value={settings.fitMode}
              onChange={(e) => void change("fitMode", e.target.value as SettingsValue["fitMode"])}
              style={box}
            >
              <option value="cover">{t("settings.fit.cover")}</option>
              <option value="contain">{t("settings.fit.contain")}</option>
              <option value="width">{t("settings.fit.width")}</option>
            </select>
          </label>

          <label style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
            {t("settings.theme")}
            <select
              aria-label={t("settings.theme")}
              value={settings.theme}
              onChange={(e) => void change("theme", e.target.value as SettingsValue["theme"])}
              style={box}
            >
              <option value="dark">{t("settings.theme.dark")}</option>
              <option value="light">{t("settings.theme.light")}</option>
            </select>
          </label>

          <label style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
            {t("common.language")}
            <LanguageSwitcher />
          </label>

          {saveError && <p role="alert" style={{ color: "#ff8a80" }}>{saveError}</p>}
        </div>
      )}
    </div>
  );
}

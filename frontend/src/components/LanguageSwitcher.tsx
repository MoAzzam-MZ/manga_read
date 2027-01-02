import { Lang, useI18n } from "../lib/i18n";

export function LanguageSwitcher() {
  const { lang, setLang, t } = useI18n();
  return (
    <select
      aria-label={t("common.language")}
      value={lang}
      onChange={(e) => setLang(e.target.value as Lang)}
      style={{ background: "#14161a", color: "#e6e6e6", borderRadius: 8, padding: 6, border: "none" }}
    >
      <option value="en">English</option>
      <option value="ar">العربية</option>
    </select>
  );
}

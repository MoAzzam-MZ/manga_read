import { useI18n } from "../lib/i18n";

export default function Home() {
  const { t } = useI18n();
  return <div data-testid="page-home">{t("home.stub")}</div>;
}

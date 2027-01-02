import { useI18n } from "../lib/i18n";

export default function Work() {
  const { t } = useI18n();
  return <div data-testid="page-work">{t("work.stub")}</div>;
}

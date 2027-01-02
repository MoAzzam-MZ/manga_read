import { useI18n } from "../lib/i18n";

export default function Meta() {
  const { t } = useI18n();
  return <div data-testid="page-meta">{t("meta.stub")}</div>;
}

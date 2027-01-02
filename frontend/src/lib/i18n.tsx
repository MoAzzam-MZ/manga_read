import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";

export type Lang = "en" | "ar";

const STORAGE_KEY = "lang";

const en = {
  "common.loading": "Loading…",
  "common.remove": "Remove",
  "common.retry": "Retry",
  "common.language": "Language",

  "home.stub": "Home page (stub)",
  "work.stub": "Work page (stub)",
  "meta.stub": "Meta page (stub)",

  "login.title": "Login",
  "login.username": "Username",
  "login.password": "Password",
  "login.signIn": "Sign in",
  "login.signingIn": "Signing in…",
  "login.invalid": "Invalid username or password",
  "login.tooMany": "Too many attempts. Try again later.",

  "library.title": "Library",
  "library.categories": "Categories",
  "library.all": "All",
  "library.uncategorized": "Uncategorized",
  "library.newCategory": "New category",
  "library.add": "Add",
  "library.sort": "Sort",
  "library.sortAdded": "Recently added",
  "library.sortTitle": "Title",
  "library.history": "History",
  "library.loading": "Loading…",
  "library.error": "Could not load the library.",
  "library.empty": "Nothing in the library yet.",
  "library.chaptersRead": "{n} chapters read",
  "library.status": "Status",
  "library.status.reading": "Reading",
  "library.status.completed": "Completed",
  "library.status.plan_to_read": "Plan to read",
  "library.status.on_hold": "On hold",
  "library.status.dropped": "Dropped",
  "library.anilistFallback": "AniList {id}",

  "history.title": "History",
  "history.library": "Library",
  "history.error": "Could not load history.",
  "history.empty": "No chapters read yet.",
  "history.workFallback": "Work {id}",
  "history.chapterFallback": "Chapter {n}",

  "read.paged": "Paged",
  "read.strip": "Long strip",
  "read.previous": "Previous",
  "read.next": "Next",
  "read.translate": "Translate",
  "read.stopTranslate": "Stop translation",
  "read.alreadyArabic": "Page is already in Arabic",
  "read.pageAlt": "Page {n}",

  "search.title": "Search",
  "search.placeholder": "Search manga…",
  "search.submit": "Search",
  "search.tab.all": "All",
  "search.tab.local": "Local",
  "search.tab.archive": "Archive",
  "search.tab.anilist": "AniList",
  "search.searching": "Searching…",
  "search.error": "Search failed.",
  "search.empty": "No results.",
  "search.partialFailure": "Some sources failed:",
  "search.adult": "18+",
  "search.groupEmpty": "No results from this source.",

  "settings.title": "Settings",
  "settings.readingDirection": "Reading direction",
  "settings.direction.LTR": "Left to right",
  "settings.direction.RTL": "Right to left",
  "settings.fitMode": "Page fit",
  "settings.fit.cover": "Cover",
  "settings.fit.contain": "Contain",
  "settings.fit.width": "Fit width",
  "settings.theme": "Theme",
  "settings.theme.dark": "Dark",
  "settings.theme.light": "Light",
  "settings.save": "Save",
  "settings.saved": "Saved",
  "settings.loading": "Loading…",
  "settings.loadError": "Could not load settings.",
  "settings.saveError": "Could not save settings.",
} as const;

export type MessageKey = keyof typeof en;

// Record over every EN key keeps the two languages in parity at compile time.
const ar: Record<MessageKey, string> = {
  "common.loading": "جارٍ التحميل…",
  "common.remove": "إزالة",
  "common.retry": "إعادة المحاولة",
  "common.language": "اللغة",

  "home.stub": "الصفحة الرئيسية (قيد الإنشاء)",
  "work.stub": "صفحة العمل (قيد الإنشاء)",
  "meta.stub": "صفحة الميتا (قيد الإنشاء)",

  "login.title": "تسجيل الدخول",
  "login.username": "اسم المستخدم",
  "login.password": "كلمة المرور",
  "login.signIn": "تسجيل الدخول",
  "login.signingIn": "جارٍ تسجيل الدخول…",
  "login.invalid": "اسم المستخدم أو كلمة المرور غير صحيحة",
  "login.tooMany": "محاولات كثيرة جدًا. حاول لاحقًا.",

  "library.title": "المكتبة",
  "library.categories": "التصنيفات",
  "library.all": "الكل",
  "library.uncategorized": "غير مصنّف",
  "library.newCategory": "تصنيف جديد",
  "library.add": "إضافة",
  "library.sort": "ترتيب",
  "library.sortAdded": "أُضيفت مؤخرًا",
  "library.sortTitle": "العنوان",
  "library.history": "السجل",
  "library.loading": "جارٍ التحميل…",
  "library.error": "تعذّر تحميل المكتبة.",
  "library.empty": "لا يوجد شيء في المكتبة بعد.",
  "library.chaptersRead": "تمت قراءة {n} فصول",
  "library.status": "الحالة",
  "library.status.reading": "قيد القراءة",
  "library.status.completed": "مكتمل",
  "library.status.plan_to_read": "أخطط لقراءته",
  "library.status.on_hold": "مؤجّل",
  "library.status.dropped": "متروك",
  "library.anilistFallback": "أنيليست {id}",

  "history.title": "السجل",
  "history.library": "المكتبة",
  "history.error": "تعذّر تحميل السجل.",
  "history.empty": "لم تقرأ أي فصول بعد.",
  "history.workFallback": "عمل {id}",
  "history.chapterFallback": "فصل {n}",

  "read.paged": "صفحات",
  "read.strip": "شريط طويل",
  "read.previous": "السابق",
  "read.next": "التالي",
  "read.translate": "ترجمة",
  "read.stopTranslate": "إيقاف الترجمة",
  "read.alreadyArabic": "الصفحة بالعربية بالفعل",
  "read.pageAlt": "صفحة {n}",

  "search.title": "البحث",
  "search.placeholder": "ابحث عن مانجا…",
  "search.submit": "بحث",
  "search.tab.all": "الكل",
  "search.tab.local": "محلي",
  "search.tab.archive": "أرشيف",
  "search.tab.anilist": "أنيليست",
  "search.searching": "جارٍ البحث…",
  "search.error": "فشل البحث.",
  "search.empty": "لا نتائج.",
  "search.partialFailure": "فشلت بعض المصادر:",
  "search.adult": "+18",
  "search.groupEmpty": "لا نتائج من هذا المصدر.",

  "settings.title": "الإعدادات",
  "settings.readingDirection": "اتجاه القراءة",
  "settings.direction.LTR": "من اليسار إلى اليمين",
  "settings.direction.RTL": "من اليمين إلى اليسار",
  "settings.fitMode": "ملاءمة الصفحة",
  "settings.fit.cover": "ملء",
  "settings.fit.contain": "احتواء",
  "settings.fit.width": "ملء العرض",
  "settings.theme": "المظهر",
  "settings.theme.dark": "داكن",
  "settings.theme.light": "فاتح",
  "settings.save": "حفظ",
  "settings.saved": "تم الحفظ",
  "settings.loading": "جارٍ التحميل…",
  "settings.loadError": "تعذّر تحميل الإعدادات.",
  "settings.saveError": "تعذّر حفظ الإعدادات.",
};

const messages: Record<Lang, Record<MessageKey, string>> = { en, ar };

function format(template: string, vars?: Record<string, string | number>): string {
  if (!vars) return template;
  return template.replace(/\{(\w+)\}/g, (_, name: string) =>
    vars[name] !== undefined ? String(vars[name]) : `{${name}}`
  );
}

export type Translator = (key: MessageKey, vars?: Record<string, string | number>) => string;

type I18nValue = { lang: Lang; setLang: (lang: Lang) => void; t: Translator };

function readLang(): Lang {
  try {
    return localStorage.getItem(STORAGE_KEY) === "ar" ? "ar" : "en";
  } catch {
    return "en";
  }
}

export function translate(lang: Lang, key: MessageKey, vars?: Record<string, string | number>): string {
  return format(messages[lang][key] ?? key, vars);
}

function applyDocumentLanguage(lang: Lang) {
  document.documentElement.lang = lang;
  document.documentElement.dir = lang === "ar" ? "rtl" : "ltr";
}

const defaultValue: I18nValue = {
  lang: "en",
  setLang: () => {},
  t: (key, vars) => translate("en", key, vars),
};

const I18nContext = createContext<I18nValue>(defaultValue);

export function I18nProvider({ children }: { children: React.ReactNode }) {
  const [lang, setLangState] = useState<Lang>(() => readLang());

  const setLang = useCallback((next: Lang) => {
    setLangState(next);
    try {
      localStorage.setItem(STORAGE_KEY, next);
    } catch {
      // storage unavailable — language still switches for this session
    }
  }, []);

  useEffect(() => {
    applyDocumentLanguage(lang);
  }, [lang]);

  const value = useMemo<I18nValue>(
    () => ({ lang, setLang, t: (key, vars) => translate(lang, key, vars) }),
    [lang, setLang]
  );

  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}

export function useI18n(): I18nValue {
  return useContext(I18nContext);
}

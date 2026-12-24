import i18n from "i18next";
import { initReactI18next } from "react-i18next";
import en from "../locales/en.json";

// All UI strings go through translation keys from day one (ADR-020).
// To add a language: copy locales/en.json, translate it, and register it here.
i18n.use(initReactI18next).init({
  resources: { en: { translation: en } },
  lng: "en",
  fallbackLng: "en",
  interpolation: { escapeValue: false }, // React escapes already
});

/**
 * Locale for dates and numbers: the browser's regional variant of the UI language ("en-GB", "en-IN"),
 * so 5 December isn't shown the American way to everyone who reads English.
 */
export const locale = (): string => {
  const lang = i18n.language.split("-")[0];
  return navigator.languages?.find((l) => l.split("-")[0] === lang) ?? i18n.language;
};

export default i18n;

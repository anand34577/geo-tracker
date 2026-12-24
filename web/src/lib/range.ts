import { endOfDay, endOfMonth, isSameDay, startOfDay, startOfMonth, startOfYear, subDays, subMonths, subYears } from "date-fns";
import i18n, { locale } from "./i18n";
import { cachedPrefs } from "./prefs";

/** A period; `preset` is set when it is a relative one ("today") that moves with the calendar. */
export type Range = { from: number; to: number; preset?: string };

export const presets: { id: string; get: () => [Date, Date] }[] = [
  { id: "today", get: () => [startOfDay(new Date()), endOfDay(new Date())] },
  { id: "yesterday", get: () => [startOfDay(subDays(new Date(), 1)), endOfDay(subDays(new Date(), 1))] },
  { id: "last7", get: () => [startOfDay(subDays(new Date(), 6)), endOfDay(new Date())] },
  { id: "last30", get: () => [startOfDay(subDays(new Date(), 29)), endOfDay(new Date())] },
  { id: "thisMonth", get: () => [startOfMonth(new Date()), endOfDay(new Date())] },
  { id: "lastMonth", get: () => [startOfMonth(subMonths(new Date(), 1)), endOfMonth(subMonths(new Date(), 1))] },
  { id: "thisYear", get: () => [startOfYear(new Date()), endOfDay(new Date())] },
  { id: "all", get: () => [new Date(2000, 0, 1), endOfDay(new Date())] },
];

export function presetRange(id: string): Range {
  const p = presets.find((x) => x.id === id) ?? presets[0];
  const [a, b] = p.get();
  return { from: a.getTime(), to: b.getTime(), preset: p.id };
}

/** The period to compare with: the same stretch of last month or year, else the equally long one just before. */
export function previousRange(r: Range): Range | null {
  const a = new Date(r.from), b = new Date(r.to);
  switch (r.preset) {
    case "all":
      return null;
    case "thisMonth":
      return { from: subMonths(a, 1).getTime(), to: subMonths(b, 1).getTime() };
    case "lastMonth":
      return { from: subMonths(a, 1).getTime(), to: endOfMonth(subMonths(a, 1)).getTime() };
    case "thisYear":
      return { from: subYears(a, 1).getTime(), to: subYears(b, 1).getTime() };
    default:
      return { from: r.from - (r.to - r.from) - 1, to: r.from - 1 };
  }
}

export function rangeLabel(r: Range): string {
  if (r.preset) return i18n.t(`range.${r.preset}`);
  const a = new Date(r.from), b = new Date(r.to);
  const withTime = a.getHours() + a.getMinutes() !== 0 || !(b.getHours() === 23 && b.getMinutes() === 59);
  // The year only when it isn't obvious: never "24 Dec" for a day two years ago.
  const year = a.getFullYear() === b.getFullYear() && b.getFullYear() === new Date().getFullYear() ? undefined : "numeric";
  const d = (x: Date) => x.toLocaleDateString(locale(), { day: "numeric", month: "short", year });
  const tm = (x: Date) => x.toLocaleTimeString(locale(), { hour: "2-digit", minute: "2-digit", hour12: cachedPrefs().clock === "12h" });
  if (isSameDay(a, b)) return withTime ? `${d(a)}, ${tm(a)} – ${tm(b)}` : d(a);
  return withTime ? `${d(a)} ${tm(a)} – ${d(b)} ${tm(b)}` : `${d(a)} – ${d(b)}`;
}

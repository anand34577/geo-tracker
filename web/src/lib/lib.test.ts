import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { PointRow } from "./api";
import { summarize, toSegments, tripStats } from "./data";
import { dateTime, dayBounds, distance, duration, longDate, shortLength, speed } from "./format";
import { visitsByWeekday } from "./places";
import { cachedPrefs } from "./prefs";
import { presetRange, previousRange, rangeLabel } from "./range";

const at = (y: number, m: number, d: number, h = 0, min = 0) => new Date(y, m - 1, d, h, min).getTime();
const day = (ts: number) => new Date(ts).toDateString();

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(at(2026, 3, 31, 15));
});
afterEach(() => vi.useRealTimers());

describe("format", () => {
  it("switches units, and never shows 1000 m", () => {
    expect(distance(999.6)).toBe("1.0 km");
    expect(distance(420)).toBe("420 m");
    expect(distance(16093.44, "imperial")).toBe("10 mi");
    expect(shortLength(100)).toBe("100 m");
    expect(shortLength(100, "imperial")).toBe("328 ft");
    expect(speed(10)).toBe("36 km/h");
  });
  it("reads durations", () => {
    expect(duration(59.6 * 60_000)).toBe("1 h");
    expect(duration(90 * 60_000)).toBe("1 h 30 min");
    expect(duration(-5)).toBe("0 min");
  });
  it("writes dates the way the browser's region does", () => {
    expect(longDate(new Date(2026, 11, 5))).toMatch(/^Saturday,? 5 December 2026$/); // the comma depends on the ICU version
    expect(dateTime(at(2026, 12, 5, 9, 5), "24h")).toBe("5 Dec 2026, 09:05");
    expect(dateTime(at(2026, 12, 5, 21, 5), "12h")).toBe("5 Dec 2026, 9:05 PM");
  });
  it("bounds a local day", () => {
    const [a, b] = dayBounds("2026-02-28");
    expect([day(a), day(b)]).toEqual([day(at(2026, 2, 28)), day(at(2026, 2, 28))]);
    expect(day(b + 1)).toBe(day(at(2026, 3, 1)));
  });
});

describe("previousRange", () => {
  const days = (r: { from: number; to: number } | null) => r && [day(r.from), day(r.to)];
  it("compares this month with the same stretch of last month, also when that is shorter", () => {
    expect(days(previousRange(presetRange("thisMonth")))).toEqual([day(at(2026, 2, 1)), day(at(2026, 2, 28))]);
  });
  it("compares whole months with whole months", () => {
    expect(days(previousRange(presetRange("lastMonth")))).toEqual([day(at(2026, 1, 1)), day(at(2026, 1, 31))]);
  });
  it("uses the equally long period just before a custom one", () => {
    const r = { from: at(2026, 1, 11), to: at(2026, 1, 21) - 1 };
    expect(previousRange(r)).toEqual({ from: at(2026, 1, 1), to: at(2026, 1, 11) - 1 });
  });
  it("has nothing to compare all time with", () => {
    expect(previousRange(presetRange("all"))).toBeNull();
  });
});

it("rangeLabel names the year unless it is this one", () => {
  expect(rangeLabel({ from: at(2026, 3, 1), to: at(2026, 3, 2) - 1 })).toBe("1 Mar");
  expect(rangeLabel({ from: at(2024, 12, 24), to: at(2024, 12, 25) - 1 })).toBe("24 Dec 2024");
});

it("cachedPrefs survives a broken or null cache", () => {
  localStorage.setItem("gt-prefs", "null");
  expect(cachedPrefs()).toEqual({});
  localStorage.setItem("gt-prefs", "{oops");
  expect(cachedPrefs()).toEqual({});
});

it("counts visits by weekday, Monday first", () => {
  expect(visitsByWeekday([[at(2026, 3, 30), 0], [at(2026, 3, 29), 0], [at(2026, 3, 23), 0]])).toEqual([2, 0, 0, 0, 0, 0, 1]);
});

describe("track helpers", () => {
  const row = (min: number, lat: number, alt: number | null = null): PointRow => [at(2026, 3, 1, 0, min), lat, 13, 10, null, alt, null];
  it("splits the line at gaps of over an hour", () => {
    expect(toSegments([row(0, 52), row(5, 52.001), row(70, 52.002)]).map((s) => s.length)).toEqual([2, 1]);
  });
  it("ignores altitude jitter when adding up climbs", () => {
    const s = tripStats([row(0, 52, 100), row(1, 52.001, 102), row(2, 52.002, 110), row(3, 52.003, 109)], 0, Infinity);
    expect([s.climb, s.descent]).toEqual([10, 0]);
  });
  it("summarizes nothing as zero", () => {
    expect(summarize(undefined)).toEqual({ distance: 0, moving: 0, places: 0 });
  });
});

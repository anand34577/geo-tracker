/** One stay as [start, end] in ms. */
export type VisitSpan = [number, number];

/** Visits per weekday they began on, Monday first. */
export function visitsByWeekday(visits: VisitSpan[]): number[] {
  const out = [0, 0, 0, 0, 0, 0, 0];
  for (const [start] of visits) out[(new Date(start).getDay() + 6) % 7]++;
  return out;
}

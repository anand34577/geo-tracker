import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from "react";
import { Link, useNavigate, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { addDays, endOfMonth, endOfYear, format, parseISO, startOfDay, startOfWeek, subDays } from "date-fns";
import { BarChart3, Building2, CalendarCheck2, ChevronRight, Clock, Globe2, MapPin, Route, Sparkles, Trophy, type LucideIcon } from "lucide-react";
import { useTranslation } from "react-i18next";
import { api, type InsightPlace, type Insights } from "../lib/api";
import { dayKey, distance, duration, longDate, modeLabel, number } from "../lib/format";
import { tz, useDays, useMonthDays, useToday } from "../lib/data";
import { usePrefs } from "../lib/prefs";
import { locale } from "../lib/i18n";
import { presetRange, presets, previousRange, type Range } from "../lib/range";
import { RangePicker } from "../components/controls";
import { PlaceIcon } from "../components/places";
import { EmptyState, ErrorState, Skeleton, cn, pageClass } from "../components/ui";
import { modeIcons } from "./TimelinePage";

/** The period lives in the URL, so going to a day and back (or reloading) keeps it. */
function useUrlRange(fallback: string): [Range, (r: Range) => void] {
  const [params, setParams] = useSearchParams();
  const today = useToday();
  const preset = params.get("range"), from = Number(params.get("from")), to = Number(params.get("to"));
  const range = useMemo<Range>(
    () => (from > 0 && to > from ? { from, to } : presetRange(presets.some((p) => p.id === preset) ? preset! : fallback)),
    [preset, from, to, fallback, today], // eslint-disable-line react-hooks/exhaustive-deps
  );
  const set = (r: Range) => setParams(r.preset ? { range: r.preset } : { from: String(r.from), to: String(r.to) }, { replace: true });
  return [range, set];
}

const useInsights = (range: Range | null) =>
  useQuery({
    queryKey: ["insights", range?.from, range?.to],
    queryFn: () => api<Insights>(`/insights?from=${range!.from}&to=${range!.to}&tz=${encodeURIComponent(tz)}`),
    enabled: !!range,
  });

export default function InsightsPage() {
  const { t } = useTranslation();
  const { units } = usePrefs();
  const [range, setRange] = useUrlRange("thisMonth");
  const [month, setMonth] = useState(new Date());
  const marked = useMonthDays(month);
  const q = useInsights(range);
  const d = q.data;
  // Compared only when the earlier period has data too: "+100%" against nothing says nothing.
  const before = useInsights(useMemo(() => previousRange(range), [range])).data;
  const change = (now: number, then: number | undefined) => (before?.days_tracked && then ? Math.round(((now - then) / then) * 100) : undefined);

  return (
    <div className={pageClass}>
      <div className="mb-8 flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-[1.75rem] leading-tight font-semibold tracking-tight">{t("insights.title")}</h1>
          <p className="mt-1 text-sm text-muted">{t("insights.subtitle")}</p>
        </div>
        <div className="flex w-full flex-wrap gap-2 sm:w-auto">
          <Link to="/insights/recap" className="inline-flex h-10 items-center gap-2 rounded-lg border border-border-strong bg-surface px-4 text-sm font-medium hover:bg-surface-2">
            <Sparkles className="size-4 text-primary" aria-hidden />
            {t("recap.open")}
          </Link>
          <RangePicker label={t("range.label")} value={range} onChange={setRange} marked={marked} onMonthChange={setMonth} className="min-w-0 flex-1 sm:w-72 sm:flex-none" />
        </div>
      </div>

      {q.isError ? (
        <ErrorState error={q.error} retry={() => q.refetch()} />
      ) : !d ? (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">{Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="h-28" />)}</div>
      ) : d.days_tracked === 0 ? (
        <EmptyState icon={BarChart3} title={t("insights.emptyTitle")} body={t("insights.emptyBody")} />
      ) : (
        <div className="space-y-6">
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            <Kpi icon={Route} label={t("summary.distance")} value={distance(d.distance, units)} change={change(d.distance, before?.distance)} />
            <Kpi icon={Clock} label={t("insights.movingTime")} value={duration(d.moving_ms)} change={change(d.moving_ms, before?.moving_ms)} />
            <Kpi icon={MapPin} label={t("insights.placesVisited")} value={number(d.places)} sub={t("insights.visitsCount", { count: d.visits })} change={change(d.places, before?.places)} />
            <Kpi icon={CalendarCheck2} label={t("insights.daysTracked")} value={number(d.days_tracked)} sub={d.countries.length > 0 ? t("insights.countriesCount", { count: d.countries.length }) : undefined} />
          </div>

          <Card title={t("insights.distanceOverTime")} icon={BarChart3}>
            <Bars daily={d.daily} range={range} units={units} />
          </Card>

          <div className="grid gap-6 lg:grid-cols-2">
            <Card title={t("insights.howYouMoved")} icon={Route}>
              {d.modes.length === 0 ? <p className="text-sm text-muted">{t("insights.noTrips")}</p> : (
                <ul className="space-y-4">
                  {d.modes.map((m) => {
                    const Icon = modeIcons[m.mode];
                    const pct = d.distance ? (m.distance / d.distance) * 100 : 0;
                    return (
                      <li key={m.mode}>
                        <div className="mb-1.5 flex items-center gap-2.5 text-sm">
                          <span className="grid size-8 place-items-center rounded-lg bg-surface-2"><Icon className="size-4" aria-hidden /></span>
                          <span className="font-medium">{modeLabel(m.mode)}</span>
                          <span className="ml-auto text-muted tabular-nums">{distance(m.distance, units)} · {duration(m.ms)}</span>
                        </div>
                        <div className="h-2 overflow-hidden rounded-full bg-surface-2" role="img" aria-label={`${Math.round(pct)}%`}>
                          <div className="h-full rounded-full bg-primary" style={{ width: `${Math.max(pct, 1)}%` }} />
                        </div>
                      </li>
                    );
                  })}
                </ul>
              )}
              {d.longest_trip && (
                <div className="mt-5 flex items-center gap-3 rounded-xl bg-primary-subtle p-3 text-sm">
                  <Trophy className="size-5 shrink-0 text-primary" aria-hidden />
                  <span>
                    {t("insights.longestTrip", { distance: distance(d.longest_trip.distance, units), mode: modeLabel(d.longest_trip.mode).toLowerCase() })}{" "}
                    <Link to={`/timeline/${dayKey(d.longest_trip.start)}`} className="font-medium text-primary">{longDate(new Date(d.longest_trip.start))}</Link>
                  </span>
                </div>
              )}
            </Card>

            <Card title={t("insights.topPlaces")} icon={MapPin}>
              <ul className="space-y-3">
                {d.top_places.map((p, i) => (
                  <li key={i}>
                    <Link to={placeLink(p)} title={t("insights.openPlace")} className="-mx-2 flex items-center gap-3 rounded-xl px-2 py-1.5 transition-colors hover:bg-surface-2">
                    <span className={cn("grid size-9 shrink-0 place-items-center rounded-xl", p.place_id ? "bg-primary text-primary-fg" : "bg-surface-2 text-muted")}>
                      <PlaceIcon name={p.icon} className="size-4" />
                    </span>
                    <div className="min-w-0 flex-1">
                      <div className="flex items-baseline justify-between gap-2">
                        <p className="truncate text-sm font-medium">{p.name || t("timeline.unknownPlace")}</p>
                        <p className="shrink-0 text-xs text-muted tabular-nums">{duration(p.ms)}</p>
                      </div>
                      <div className="mt-1 h-1.5 overflow-hidden rounded-full bg-surface-2">
                        <div className="h-full rounded-full bg-primary/70" style={{ width: `${(p.ms / d.top_places[0].ms) * 100}%` }} />
                      </div>
                    </div>
                    <ChevronRight className="size-4 shrink-0 text-subtle" aria-hidden />
                    </Link>
                  </li>
                ))}
              </ul>
            </Card>
          </div>

          <div className="grid gap-6 lg:grid-cols-2">
            <Card title={t("insights.countries")} icon={Globe2}>
              {d.countries.length === 0 ? <p className="text-sm text-muted">{t("insights.noPlaceNames")}</p> : (
                <ul className="flex flex-wrap gap-2">
                  {d.countries.map((c) => (
                    <li key={c.name}>
                      <Link to={`/timeline/${dayKey(c.last)}`} title={t("insights.openLast")} className="flex items-center gap-2 rounded-full border border-border py-1 pr-3 pl-1.5 text-sm transition-colors hover:border-primary hover:bg-primary-subtle">
                        <span className="text-base leading-none" aria-hidden>{flag(c.name)}</span>
                        {countryName(c.name)}
                        <span className="text-xs text-subtle">{duration(c.ms)}</span>
                      </Link>
                    </li>
                  ))}
                </ul>
              )}
            </Card>
            <Card title={t("insights.cities")} icon={Building2}>
              {d.cities.length === 0 ? <p className="text-sm text-muted">{t("insights.noPlaceNames")}</p> : (
                <ul className="flex flex-wrap gap-2">
                  {d.cities.map((c) => (
                    <li key={c.name + c.country}>
                      <Link to={`/timeline/${dayKey(c.last)}`} title={t("insights.openLast")} className="block rounded-full bg-surface-2 px-3 py-1 text-sm transition-colors hover:bg-primary-subtle hover:text-primary">
                        {c.name} <span className="text-xs text-subtle">· {t("insights.visitsCount", { count: c.visits })}</span>
                      </Link>
                    </li>
                  ))}
                </ul>
              )}
            </Card>
          </div>

          <Card title={t("insights.activity")} icon={CalendarCheck2}>
            <ActivityGrid />
          </Card>
        </div>
      )}
    </div>
  );
}

const regionNames = (() => {
  try {
    return new Intl.DisplayNames([locale()], { type: "region" });
  } catch {
    return null;
  }
})();
export const countryName = (code: string) => regionNames?.of(code) ?? code;
/** "GB" → 🇬🇧 (regional indicator letters). */
export const flag = (code: string) => (/^[A-Z]{2}$/i.test(code) ? String.fromCodePoint(...[...code.toUpperCase()].map((c) => 0x1f1a5 + c.charCodeAt(0))) : "🏳️");
/** Saved places open on the Places map; other spots open the day you were last there. */
export const placeLink = (p: InsightPlace) => (p.place_id ? `/places?place=${p.place_id}` : `/timeline/${dayKey(p.last)}`);

export function Kpi({ icon: Icon, label, value, sub, change }: { icon: LucideIcon; label: string; value: string; sub?: string; /** % against the period before. */ change?: number }) {
  const { t } = useTranslation();
  return (
    <div className="gt-rise group relative overflow-hidden rounded-2xl border border-border bg-surface p-4 shadow-card transition-shadow hover:shadow-pop">
      <span className="pointer-events-none absolute -top-10 -right-10 size-28 rounded-full bg-primary/5 transition-transform duration-300 group-hover:scale-125" aria-hidden />
      <div className="relative flex items-center gap-2 text-sm text-muted">
        <span className="grid size-8 place-items-center rounded-xl bg-primary-subtle text-primary ring-1 ring-primary/10"><Icon className="size-4" aria-hidden /></span>
        {label}
      </div>
      <p className="relative mt-3 text-[1.65rem] leading-none font-semibold tracking-tight tabular-nums">{value}</p>
      {(sub || change != null) && (
        <p className="relative mt-1.5 flex flex-wrap gap-x-2 text-xs text-subtle">
          {sub && <span>{sub}</span>}
          {change != null && <span title={t("insights.vsPrevious")} className="tabular-nums">{change === 0 ? t("insights.same") : t("insights.change", { pct: `${change > 0 ? "+" : "−"}${Math.abs(change)}%` })}</span>}
        </p>
      )}
    </div>
  );
}

export function Card({ title, icon: Icon, children }: { title: string; icon: LucideIcon; children: React.ReactNode }) {
  return (
    <section className="rounded-2xl border border-border bg-surface p-5 shadow-card">
      <h2 className="mb-4 flex items-center gap-2 font-semibold"><Icon className="size-4 text-subtle" aria-hidden />{title}</h2>
      {children}
    </section>
  );
}

/** Distance per day, week or month depending on the range length. */
function Bars({ daily, range, units }: { daily: Insights["daily"]; range: Range; units: "metric" | "imperial" }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [hover, setHover] = useState<number | null>(null);
  const buckets = useMemo(() => {
    const byDay = new Map(daily.map((d) => [d.day, d]));
    const first = daily[0] ? parseISO(daily[0].day) : new Date(range.from);
    const start = startOfDay(range.preset === "all" ? first : new Date(Math.max(range.from, first.getTime() - 86400e3 * 3)));
    // Calendar periods show their full length so a few days in don't fill the chart.
    const end = startOfDay(range.preset === "thisMonth" ? endOfMonth(range.from) : range.preset === "thisYear" ? endOfYear(range.from) : new Date(Math.min(range.to, Date.now())));
    const days = Math.round((end.getTime() - start.getTime()) / 86400e3) + 1;
    const unit = days <= 62 ? "day" : days <= 400 ? "week" : "month";
    const out: { key: string; label: string; distance: number; day?: string }[] = [];
    for (let d = start; d <= end; d = addDays(d, 1)) {
      const k = unit === "day" ? format(d, "yyyy-MM-dd") : unit === "week" ? format(startOfWeek(d, { weekStartsOn: 1 }), "yyyy-MM-dd") : format(d, "yyyy-MM");
      if (out.at(-1)?.key !== k) {
        out.push({ key: k, day: unit === "day" ? k : undefined, distance: 0,
          label: unit === "month" ? d.toLocaleDateString(locale(), { month: "short", year: "2-digit" }) : d.toLocaleDateString(locale(), { day: "numeric", month: "short" }) });
      }
      out.at(-1)!.distance += byDay.get(format(d, "yyyy-MM-dd"))?.distance ?? 0;
    }
    return { out, unit };
  }, [daily, range]);
  const max = Math.max(1, ...buckets.out.map((b) => b.distance));
  const W = 100 / buckets.out.length;
  const h = hover != null ? buckets.out[hover] : null;
  return (
    <div>
      <div className="mb-2 h-5 text-sm text-muted tabular-nums" aria-live="polite">
        {h ? <><span className="font-medium text-fg">{h.label}</span> · {distance(h.distance, units)}</> : t(`insights.per.${buckets.unit}`)}
      </div>
      <svg viewBox="0 0 100 40" preserveAspectRatio="none" className="h-44 w-full" role="img" aria-label={t("insights.distanceOverTime")} onPointerLeave={() => setHover(null)}>
        {[0.25, 0.5, 0.75].map((y) => <line key={y} x1="0" x2="100" y1={40 * y} y2={40 * y} stroke="var(--border)" strokeWidth="0.15" vectorEffect="non-scaling-stroke" />)}
        {buckets.out.map((b, i) => {
          const bh = (b.distance / max) * 38;
          return (
            <g key={b.key} onPointerEnter={() => setHover(i)} onClick={() => b.day && navigate(`/timeline/${b.day}`)} className={b.day ? "cursor-pointer" : undefined}>
              <rect x={i * W} y="0" width={W} height="40" fill="transparent" />
              <rect x={i * W + W * 0.15} y={40 - Math.max(bh, b.distance ? 0.6 : 0.3)} width={W * 0.7} height={Math.max(bh, b.distance ? 0.6 : 0.3)} rx="0.4"
                fill={hover === i ? "var(--primary-hover)" : b.distance ? "var(--primary)" : "var(--surface-3)"} />
            </g>
          );
        })}
      </svg>
      <div className="mt-1 flex justify-between text-[11px] text-subtle">
        <span>{buckets.out[0]?.label}</span>
        <span>{buckets.out.at(-1)?.label}</span>
      </div>
    </div>
  );
}

/** A year of tracked days, GitHub-style. Click a day to open it; arrow keys move between tracked days. */
function ActivityGrid() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const end = startOfDay(new Date());
  const start = startOfWeek(subDays(end, 364), { weekStartsOn: 1 });
  const days = useDays(start.getTime(), end.getTime() + 86400e3 - 1).data ?? {};
  const max = Math.max(1, ...Object.values(days));
  const weeks: Date[][] = [];
  for (let d = start; d <= end; d = addDays(d, 1)) {
    if (weeks.length === 0 || weeks.at(-1)!.length === 7) weeks.push([]);
    weeks.at(-1)!.push(d);
  }
  const level = (n: number) => (n ? Math.min(4, 1 + Math.floor((Math.log(n) / Math.log(max + 1)) * 4)) : 0);
  const shades = ["bg-surface-2", "bg-primary/25", "bg-primary/45", "bg-primary/70", "bg-primary"];
  const scroller = useRef<HTMLDivElement>(null);
  // A year is wider than most screens: start at today, not a year ago.
  useEffect(() => { scroller.current?.scrollTo({ left: scroller.current.scrollWidth }); }, []);
  // One tab stop for the whole grid (the latest tracked day), not one per day.
  const tracked = Object.keys(days).filter((k) => days[k] > 0 && k >= format(start, "yyyy-MM-dd") && k <= format(end, "yyyy-MM-dd")).sort();
  const [current, setCurrent] = useState<string | null>(null);
  const stop = current && days[current] ? current : tracked.at(-1);
  const onKey = (e: KeyboardEvent<HTMLButtonElement>, day: Date) => {
    const step = { ArrowUp: -1, ArrowDown: 1, ArrowLeft: -7, ArrowRight: 7 }[e.key];
    let to = e.key === "Home" ? tracked[0] : e.key === "End" ? tracked.at(-1) : undefined;
    if (step) for (let d = addDays(day, step); !to && d >= start && d <= end; d = addDays(d, step)) if (days[format(d, "yyyy-MM-dd")]) to = format(d, "yyyy-MM-dd");
    if (!step && !to) return;
    e.preventDefault();
    if (!to) return;
    setCurrent(to);
    scroller.current?.querySelector<HTMLElement>(`[data-day="${to}"]`)?.focus();
  };
  return (
    <div>
      <div ref={scroller} className="overflow-x-auto pb-2">
        <div className="flex w-max" role="grid" aria-label={t("insights.activity")}>
          {weeks.map((w, i) => (
            <div key={i} className="flex flex-col" role="row">
              {w.map((d) => {
                const k = format(d, "yyyy-MM-dd");
                const n = days[k] ?? 0;
                const label = `${longDate(d)}: ${n ? t("insights.pointsCount", { count: n }) : t("insights.noData")}`;
                // The cell is big enough to tap (24 px); the square inside leaves the gaps.
                const square = <span className={cn("size-5 rounded-[4px] transition-transform", shades[level(n)], !!n && "group-hover:scale-110")} />;
                const cell = "grid size-6 place-items-center";
                return n ? (
                  <button key={k} type="button" role="gridcell" data-day={k} tabIndex={k === stop ? 0 : -1} title={label} aria-label={label}
                    onClick={() => navigate(`/timeline/${k}`)} onFocus={() => setCurrent(k)} onKeyDown={(e) => onKey(e, d)} className={cn(cell, "group")}>{square}</button>
                ) : (
                  <div key={k} role="gridcell" title={label} aria-label={label} className={cell}>{square}</div>
                );
              })}
            </div>
          ))}
        </div>
      </div>
      <div className="mt-2 flex items-center justify-end gap-1.5 text-[11px] text-subtle">
        {t("insights.less")}
        {shades.map((s) => <span key={s} className={cn("size-3 rounded-[3px]", s)} />)}
        {t("insights.more")}
      </div>
    </div>
  );
}

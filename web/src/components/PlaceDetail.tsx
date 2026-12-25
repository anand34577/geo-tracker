import { useMemo, useRef, useState, type ReactNode } from "react";
import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { ArrowLeft, CalendarDays, Clock, Copy, ExternalLink, EyeOff, Hourglass, MoreHorizontal, Move, Pencil, Repeat, Trash2, type LucideIcon } from "lucide-react";
import { useTranslation } from "react-i18next";
import { api, type Place } from "../lib/api";
import { copyText } from "../lib/clipboard";
import { ago, dayKey, duration, number, shortLength, time } from "../lib/format";
import { locale } from "../lib/i18n";
import { osmUrl } from "../lib/links";
import { usePrefs } from "../lib/prefs";
import { visitsByWeekday, type VisitSpan } from "../lib/places";
import { Popover } from "./controls";
import { MenuItem } from "./MenuItem";
import { PlaceIcon } from "./places";
import { Button, ErrorState, ShowMore, Skeleton, useLimit, useToast } from "./ui";

/** One saved place: how often you go, for how long, on which days, and every visit. */
export function PlaceDetail({ place, onBack, onEdit, onMove, onDelete }: { place: Place; onBack: () => void; onEdit: () => void; onMove: () => void; onDelete: () => void }) {
  const { t } = useTranslation();
  const toast = useToast();
  const { units, clock } = usePrefs();
  const menuBtn = useRef<HTMLButtonElement>(null);
  const [menu, setMenu] = useState(false);
  const page = useLimit(20, place.id);
  const visits = useQuery({ queryKey: ["place-visits", place.id], queryFn: () => api<VisitSpan[]>(`/places/${place.id}/visits`) });
  const byDay = useMemo(() => visitsByWeekday(visits.data ?? []), [visits.data]);
  const pick = (run: () => void) => () => { setMenu(false); run(); };
  const copy = async () => {
    const ok = await copyText(`${place.lat.toFixed(6)}, ${place.lon.toFixed(6)}`);
    toast(ok ? "success" : "error", t(ok ? "common.copied" : "common.copyFailed"));
  };

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="border-b border-border p-4">
        <div className="mb-3 flex items-center justify-between">
          <Button variant="ghost" size="sm" icon={ArrowLeft} className="-ml-2" onClick={onBack}>{t("places.all")}</Button>
          <div className="flex">
            <Button variant="ghost" size="icon" className="size-9" onClick={onEdit} aria-label={t("places.edit")} title={t("places.edit")}><Pencil className="size-4" /></Button>
            <Button ref={menuBtn} variant="ghost" size="icon" className="size-9" aria-haspopup="menu" aria-expanded={menu} onClick={() => setMenu(!menu)} aria-label={t("places.menu")} title={t("places.menu")}><MoreHorizontal className="size-4" /></Button>
            <Popover menu={t("places.menu")} anchor={menuBtn} open={menu} onClose={() => setMenu(false)} align="end" className="w-60 p-1.5">
              <MenuItem icon={Move} label={t("places.move")} onClick={pick(onMove)} />
              <MenuItem icon={Copy} label={t("common.copyCoordinates")} onClick={pick(copy)} />
              <MenuItem icon={ExternalLink} label={t("common.openInOsm")} href={osmUrl(place.lat, place.lon)} onClick={() => setMenu(false)} />
              <div className="my-1 h-px bg-border" />
              <MenuItem icon={Trash2} label={t("common.delete")} onClick={pick(onDelete)} danger />
            </Popover>
          </div>
        </div>
        <div className="flex items-center gap-3">
          <span className="grid size-12 shrink-0 place-items-center rounded-2xl bg-primary text-primary-fg shadow-btn"><PlaceIcon name={place.icon} className="size-6" /></span>
          <div className="min-w-0">
            <h1 className="truncate text-xl font-semibold tracking-tight">{place.name}</h1>
            <p className="flex items-center gap-2 text-sm text-muted">
              {t("places.within", { length: shortLength(place.radius, units) })}
              {place.private && <span className="flex items-center gap-1"><EyeOff className="size-3.5" aria-hidden />{t("places.private")}</span>}
            </p>
          </div>
        </div>
      </div>
      <div className="min-h-0 flex-1 overflow-y-auto">
        {visits.isError ? (
          <ErrorState error={visits.error} retry={() => visits.refetch()} />
        ) : !visits.data ? (
          <div className="space-y-3 p-4"><Skeleton className="h-32" /><Skeleton className="h-28" /></div>
        ) : visits.data.length === 0 ? (
          <p className="p-6 text-center text-sm text-muted">{t("places.noVisitsLong")}</p>
        ) : (
          <>
            <dl className="grid grid-cols-2 gap-2 p-4">
              <Tile icon={Repeat} label={t("places.statVisits")}>{number(place.visits)}</Tile>
              <Tile icon={Clock} label={t("places.statTotal")}>{duration(place.total_ms)}</Tile>
              <Tile icon={Hourglass} label={t("places.statAverage")}>{duration(place.total_ms / Math.max(1, place.visits))}</Tile>
              <Tile icon={CalendarDays} label={t("places.statLast")}>{place.last_visit ? ago(place.last_visit) : "–"}</Tile>
            </dl>
            <Weekdays counts={byDay} />
            <h2 className="border-t border-border px-4 pt-4 pb-1 text-sm font-semibold">{t("places.history")}</h2>
            <ul className="px-2 pb-2">
              {visits.data.slice(0, page.limit).map(([start, end]) => (
                <li key={start}>
                  <Link to={`/timeline/${dayKey(start)}`} className="flex items-baseline justify-between gap-3 rounded-lg px-2 py-2 text-sm hover:bg-surface-2">
                    <span className="min-w-0 truncate font-medium">{new Date(start).toLocaleDateString(locale(), { weekday: "short", day: "numeric", month: "short", year: "numeric" })}</span>
                    <span className="shrink-0 text-muted tabular-nums">{time(start, clock)} · {duration(end - start)}</span>
                  </Link>
                </li>
              ))}
            </ul>
            <ShowMore total={visits.data.length} limit={page.limit} onMore={page.more} step={page.step} />
          </>
        )}
      </div>
    </div>
  );
}

function Tile({ icon: Icon, label, children }: { icon: LucideIcon; label: string; children: ReactNode }) {
  return (
    <div className="rounded-xl border border-border bg-surface-2/60 px-3 py-2">
      <dt className="flex items-center gap-1 text-[11px] text-subtle"><Icon className="size-3 text-primary" aria-hidden />{label}</dt>
      <dd className="mt-0.5 truncate text-[15px] font-semibold tabular-nums">{children}</dd>
    </div>
  );
}

/** Visits per weekday, Monday first. */
function Weekdays({ counts }: { counts: number[] }) {
  const { t } = useTranslation();
  const max = Math.max(1, ...counts);
  const name = (i: number, weekday: "short" | "long") => new Date(2024, 0, 1 + i).toLocaleDateString(locale(), { weekday }); // 1 Jan 2024 was a Monday
  return (
    <div className="border-t border-border p-4">
      <h2 className="mb-3 text-sm font-semibold">{t("places.byWeekday")}</h2>
      <ul className="grid grid-cols-7 gap-1.5 text-center">
        {counts.map((n, i) => (
          <li key={i} aria-label={`${name(i, "long")}: ${t("insights.visitsCount", { count: n })}`}>
            <span className="text-[11px] text-muted tabular-nums" aria-hidden>{n}</span>
            <span className="mt-1 flex h-14 items-end overflow-hidden rounded-md bg-surface-2" aria-hidden>
              <span className="w-full rounded-md bg-primary" style={{ height: `${(n / max) * 100}%` }} />
            </span>
            <span className="mt-1 block text-[11px] text-subtle" aria-hidden>{name(i, "short")}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}

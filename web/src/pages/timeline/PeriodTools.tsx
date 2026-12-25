import { useRef, useState } from "react";
import { useNavigate } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { CalendarPlus, ChevronRight, Download, History, MoreHorizontal, Share2, Trash2, Undo2 } from "lucide-react";
import { parseISO } from "date-fns";
import { useTranslation } from "react-i18next";
import { api, refreshLocationData, type Memory, type Prefs, type RemovedVisit } from "../../lib/api";
import { tz } from "../../lib/data";
import { distance, duration, longDate, time } from "../../lib/format";
import { rangeLabel } from "../../lib/range";
import { Popover } from "../../components/controls";
import { MenuItem } from "../../components/MenuItem";
import { Button, ConfirmDialog, useToast } from "../../components/ui";
import { useVisitEdit } from "./useVisitEdit";

/** What you can do with the day or period on screen: share it, take it with you, or delete it. */
export function PeriodMenu({ from, to, day, onAddVisit }: { from: number; to: number; day: boolean; onAddVisit: () => void }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const toast = useToast();
  const btn = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const close = () => setOpen(false);
  const del = useMutation({
    mutationFn: () => api<{ deleted: number; visits: number }>(`/points?from=${from}&to=${to}`, { method: "DELETE" }),
    onSuccess: (r) => {
      refreshLocationData();
      toast("success", r.deleted || !r.visits ? t("data.deleted", { count: r.deleted }) : t("data.deletedVisits", { count: r.visits }));
      setDeleting(false);
    },
  });
  const label = t(day ? "timeline.dayMenu" : "timeline.periodMenu");
  return (
    <>
      <Button ref={btn} variant="ghost" size="icon" className="size-8" aria-haspopup="menu" aria-expanded={open} aria-label={label} title={label} onClick={() => setOpen(!open)}>
        <MoreHorizontal className="size-4" />
      </Button>
      <Popover menu={label} anchor={btn} open={open} onClose={close} align="end" className="w-60 p-1.5">
        <MenuItem icon={CalendarPlus} label={t("addVisit.title")} onClick={() => { close(); onAddVisit(); }} />
        <MenuItem icon={Share2} label={t("timeline.sharePeriod")} onClick={() => navigate(`/sharing?from=${from}&to=${to}`)} />
        <MenuItem icon={Download} label={t("timeline.downloadGpx")} href={`/api/v1/export?format=gpx&from=${from}&to=${to}`} download onClick={close} />
        <div className="my-1 h-px bg-border" />
        <MenuItem icon={Trash2} label={t("timeline.deletePeriod")} onClick={() => { close(); setDeleting(true); }} danger />
      </Popover>
      <ConfirmDialog open={deleting} onClose={() => setDeleting(false)} onConfirm={() => del.mutate()} loading={del.isPending} typeToConfirm="delete"
        title={t("data.deleteConfirmTitle")} body={t("data.deleteConfirmBody", { period: rangeLabel({ from, to }) })} confirmLabel={t("common.delete")} />
    </>
  );
}

/** Visits deleted from this period. The undo toast is gone after seconds; this is the way back later. */
export function RemovedVisits({ from, to }: { from: number; to: number }) {
  const { t } = useTranslation();
  const editVisit = useVisitEdit();
  const [open, setOpen] = useState(false);
  const removed = useQuery({ queryKey: ["removed", from, to], queryFn: () => api<RemovedVisit[]>(`/visits/removed?from=${from}&to=${to}`) }).data ?? [];
  if (removed.length === 0) return null;
  return (
    <div className="border-t border-border px-4 py-3 text-sm">
      <button onClick={() => setOpen(!open)} aria-expanded={open} className="flex w-full items-center justify-between text-muted hover:text-fg">
        {t("timeline.removedCount", { count: removed.length })}
        <span className="font-medium text-primary">{t(open ? "timeline.hideRemoved" : "timeline.showRemoved")}</span>
      </button>
      {open && (
        <ul className="mt-2 space-y-1">
          {removed.map((v) => (
            <li key={v.start} className="flex items-center justify-between gap-3 rounded-lg bg-surface-2 py-1.5 pr-1.5 pl-3">
              <span className="min-w-0">
                <span className="block truncate font-medium">{v.name || t("timeline.unknownPlace")}</span>
                <span className="block text-xs text-subtle tabular-nums">{time(v.start)} · {duration(v.end - v.start)}</span>
              </span>
              <Button size="sm" variant="ghost" icon={Undo2} onClick={() => editVisit(v, { hidden: false }, t("timeline.restored"))}>{t("timeline.restore")}</Button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

/** Where you were on this calendar day in earlier years. */
export function Memories({ day, units, onOpen }: { day: string; units: Prefs["units"]; onOpen: (day: string) => void }) {
  const { t } = useTranslation();
  const memories = useQuery({
    queryKey: ["memories", day],
    queryFn: () => api<Memory[]>(`/memories?date=${day}&tz=${encodeURIComponent(tz)}`),
    staleTime: 60 * 60_000,
  }).data ?? [];
  if (memories.length === 0) return null;
  return (
    <section className="border-t border-border p-4" aria-label={t("timeline.onThisDay")}>
      <h2 className="mb-2 flex items-center gap-2 text-sm font-semibold"><History className="size-4 text-primary" aria-hidden />{t("timeline.onThisDay")}</h2>
      <ul className="space-y-1.5">
        {memories.map((m) => (
          <li key={m.day}>
            <button onClick={() => onOpen(m.day)} title={longDate(parseISO(m.day))} className="flex w-full items-center gap-3 rounded-xl bg-surface-2/60 px-3 py-2.5 text-left text-sm transition-colors hover:bg-surface-2">
              <span className="min-w-0 flex-1">
                <span className="block truncate font-medium">{m.places.join(", ") || t("timeline.unknownPlace")}</span>
                <span className="block text-xs text-muted tabular-nums">{t("timeline.yearsAgo", { count: m.years })}{m.distance > 0 && ` · ${distance(m.distance, units)}`}</span>
              </span>
              <ChevronRight className="size-4 shrink-0 text-subtle" aria-hidden />
            </button>
          </li>
        ))}
      </ul>
    </section>
  );
}

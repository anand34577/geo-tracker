import { useCallback, useEffect, useMemo, useState } from "react";
import { useSearchParams } from "react-router";
import { useMutation } from "@tanstack/react-query";
import { ChevronRight, EyeOff, MapPin, MousePointerClick, Move, Search } from "lucide-react";
import { useTranslation } from "react-i18next";
import { api, refreshLocationData, type Place } from "../lib/api";
import { ago, duration, number } from "../lib/format";
import { usePlaces } from "../lib/data";
import { AddressSearch } from "../components/AddressSearch";
import MapView from "../components/MapView";
import { PlaceDetail } from "../components/PlaceDetail";
import { PlaceDialog, PlaceIcon, type PlaceDraft } from "../components/places";
import { Button, ConfirmDialog, EmptyState, ErrorState, Input, Skeleton, useToast } from "../components/ui";
import { Select } from "../components/controls";

type SortBy = "time" | "recent" | "visits" | "name";
const SORT_KEY = "gt-places-sort";
const sorters: Record<SortBy, (a: Place, b: Place) => number> = {
  time: (a, b) => b.total_ms - a.total_ms,
  recent: (a, b) => (b.last_visit ?? 0) - (a.last_visit ?? 0),
  visits: (a, b) => b.visits - a.visits,
  name: (a, b) => a.name.localeCompare(b.name),
};
/** Rendering hundreds of rows at once makes the panel sluggish on phones; grow on demand. */
const PAGE = 100;

export default function PlacesPage() {
  const { t } = useTranslation();
  const toast = useToast();
  const places = usePlaces();
  const [draft, setDraft] = useState<PlaceDraft | null>(null);
  const [deleting, setDeleting] = useState<Place | null>(null);
  const [focus, setFocus] = useState<{ lon: number; lat: number; key: number } | null>(null);
  const [q, setQ] = useState("");
  const [limit, setLimit] = useState(PAGE);
  const [sort, setSortState] = useState<SortBy>(() => {
    try {
      const v = localStorage.getItem(SORT_KEY) as SortBy | null;
      return v && v in sorters ? v : "time";
    } catch {
      return "time";
    }
  });
  const setSort = (v: SortBy) => {
    setSortState(v);
    try {
      localStorage.setItem(SORT_KEY, v);
    } catch {
      /* private mode */
    }
  };
  // The open place lives in the URL (?place=), so links to it and the back button work.
  const [params, setParams] = useSearchParams();
  const selected = places.data?.find((x) => x.id === Number(params.get("place"))) ?? null;
  const open = useCallback((id: number | null) => setParams(id ? { place: String(id) } : {}), [setParams]);
  const [moving, setMoving] = useState<Place | null>(null);
  useEffect(() => {
    if (selected) setFocus({ lon: selected.lon, lat: selected.lat, key: Date.now() });
    setMoving(null);
  }, [selected?.id]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => {
    if (!moving) return;
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && setMoving(null);
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [moving]);

  const move = useMutation({
    mutationFn: ({ place, lat, lon }: { place: Place; lat: number; lon: number }) => api(`/places/${place.id}`, { method: "PUT", body: { ...place, lat, lon } }),
    onSuccess: refreshLocationData,
  });
  const onMapClick = (lon: number, lat: number) => {
    if (!moving) return setDraft({ lon, lat });
    const from = moving;
    setMoving(null);
    move.mutate({ place: from, lat, lon }, {
      onSuccess: () => toast("success", t("places.moved", { name: from.name }), { label: t("timeline.undo"), run: () => move.mutate({ place: from, lat: from.lat, lon: from.lon }) }),
    });
  };
  const pins = useMemo(() => places.data?.map((p) => ({ id: p.id, name: p.name, icon: p.icon, lon: p.lon, lat: p.lat, active: p.id === selected?.id })), [places.data, selected?.id]);

  const del = useMutation({
    mutationFn: (p: Place) => api(`/places/${p.id}`, { method: "DELETE" }),
    onSuccess: (_, p) => {
      open(null);
      refreshLocationData();
      toast("success", t("places.deleted", { name: p.name }));
      setDeleting(null);
    },
  });

  const all = places.data ?? [];
  const needle = q.trim().toLowerCase();
  const list = all.filter((p) => !needle || p.name.toLowerCase().includes(needle)).sort(sorters[sort]);

  return (
    <div className="absolute inset-0 flex flex-col md:flex-row">
      <div className="order-2 flex min-h-0 flex-1 flex-col bg-surface md:order-1 md:w-[400px] md:flex-none md:border-r md:border-border">
        {selected ? (
          <PlaceDetail place={selected} onBack={() => open(null)} onEdit={() => setDraft(selected)} onMove={() => setMoving(selected)} onDelete={() => setDeleting(selected)} />
        ) : (
          <>
            <div className="border-b border-border p-4">
              <h1 className="text-xl font-semibold tracking-tight">
                {t("places.title")}
                {all.length > 0 && <span className="ml-2 text-sm font-normal text-muted tabular-nums">{number(all.length)}</span>}
              </h1>
              <p className="mt-1 flex items-center gap-1.5 text-sm text-muted">
                <MousePointerClick className="size-4 shrink-0" aria-hidden />
                {t("places.addHint")}
              </p>
              <AddressSearch className="mt-3" onPick={(h) => { setFocus({ lon: h.lon, lat: h.lat, key: Date.now() }); setDraft({ lon: h.lon, lat: h.lat, name: h.name }); }} />
              {all.length > 5 && (
                <div className="mt-3 flex gap-2">
                  <div className="relative min-w-0 flex-1">
                    <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-subtle" aria-hidden />
                    <Input type="search" value={q} onChange={(e) => { setQ(e.target.value); setLimit(PAGE); }} placeholder={t("places.filter")} aria-label={t("places.filter")} className="pl-9" />
                  </div>
                  <Select label={t("places.sortLabel")} value={sort} onChange={setSort} className="w-40 shrink-0" options={[
                    { value: "time", label: t("places.sort.time") },
                    { value: "recent", label: t("places.sort.recent") },
                    { value: "visits", label: t("places.sort.visits") },
                    { value: "name", label: t("places.sort.name") },
                  ]} />
                </div>
              )}
            </div>
            <div className="min-h-0 flex-1 overflow-y-auto">
              {places.isError ? (
                <ErrorState error={places.error} retry={() => places.refetch()} />
              ) : places.isPending ? (
                <div className="space-y-3 p-4">{[0, 1, 2].map((i) => <Skeleton key={i} className="h-16" />)}</div>
              ) : all.length === 0 ? (
                <EmptyState icon={MapPin} title={t("places.emptyTitle")} body={t("places.emptyBody")} />
              ) : list.length === 0 ? (
                <p className="p-6 text-center text-sm text-muted">{t("places.noMatch", { q })}</p>
              ) : (
                <ul className="p-3">
                  {list.slice(0, limit).map((p) => (
                    <li key={p.id}>
                      <button className="flex w-full items-center gap-3 rounded-xl p-3 text-left transition-colors hover:bg-surface-2" onClick={() => open(p.id)}>
                        <span className="grid size-10 shrink-0 place-items-center rounded-xl bg-primary text-primary-fg">
                          <PlaceIcon name={p.icon} className="size-5" />
                        </span>
                        <span className="min-w-0 flex-1">
                          <span className="flex items-center gap-1.5 font-medium">
                            <span className="truncate">{p.name}</span>
                            {p.private && <span className="flex shrink-0 items-center gap-1 rounded-full bg-surface-3 px-2 py-0.5 text-[11px] text-muted"><EyeOff className="size-3" aria-hidden />{t("places.privateBadge")}</span>}
                          </span>
                          <span className="block truncate text-sm text-muted">
                            {p.visits
                              ? t("places.stats", { count: p.visits, time: duration(p.total_ms), last: p.last_visit ? ago(p.last_visit) : "" })
                              : t("places.noVisits")}
                          </span>
                        </span>
                        <ChevronRight className="size-4 shrink-0 text-subtle" aria-hidden />
                      </button>
                    </li>
                  ))}
                  {list.length > limit && (
                    <li className="flex justify-center p-3">
                      <Button size="sm" onClick={() => setLimit(limit + PAGE)}>{t("places.showMore", { count: list.length - limit })}</Button>
                    </li>
                  )}
                </ul>
              )}
            </div>
          </>
        )}
      </div>
      <div className="relative order-1 h-[42dvh] shrink-0 md:order-2 md:h-auto md:flex-1">
        {moving && (
          <div role="status" className="gt-pop absolute inset-x-3 top-3 z-20 mx-auto flex w-fit max-w-[calc(100%-8rem)] items-center gap-3 rounded-xl border border-border bg-surface py-2 pr-2 pl-4 text-sm shadow-pop">
            <Move className="size-4 shrink-0 text-primary" aria-hidden />
            <span>{t("places.moveHint", { name: moving.name })}</span>
            <Button size="sm" onClick={() => setMoving(null)}>{t("common.cancel")}</Button>
          </div>
        )}
        <MapView
          className="h-full"
          label={t("places.mapLabel")}
          places={places.data}
          placePins={pins}
          onPlaceClick={(id) => !moving && open(id)}
          fit={places.data?.length ? "places" : undefined}
          focus={focus}
          onMapClick={onMapClick}
        />
      </div>
      <PlaceDialog draft={draft} onClose={() => setDraft(null)} onSaved={(p) => !draft?.id && open(p.id)} />
      <ConfirmDialog
        open={!!deleting}
        onClose={() => setDeleting(null)}
        onConfirm={() => deleting && del.mutate(deleting)}
        loading={del.isPending}
        title={t("places.deleteTitle", { name: deleting?.name })}
        body={t("places.deleteBody")}
        confirmLabel={t("common.delete")}
      />
    </div>
  );
}

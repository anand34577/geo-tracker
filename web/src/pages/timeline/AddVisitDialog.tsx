import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { MapPin, Search } from "lucide-react";
import { format, parseISO } from "date-fns";
import { useTranslation } from "react-i18next";
import { api, refreshLocationData, useConfig, type GeocodeHit } from "../../lib/api";
import { usePlaces } from "../../lib/data";
import { AddressSearch } from "../../components/AddressSearch";
import { Select } from "../../components/controls";
import { PlaceIcon } from "../../components/places";
import { Button, Dialog, Field, Input, Notice, useToast } from "../../components/ui";

const HOUR = 3_600_000;
const inputValue = (ts: number) => format(ts, "yyyy-MM-dd'T'HH:mm"); // what <input type="datetime-local"> takes

/** An hour at noon on that day, or the last hour when noon hasn't passed yet. */
function suggestedTimes(day: string): [string, string] {
  const noon = parseISO(`${day}T12:00`).getTime();
  const start = noon + HOUR <= Date.now() ? noon : Date.now() - HOUR;
  return [inputValue(start), inputValue(start + HOUR)];
}

/** Adds a visit the phone missed: it was off, at home or out of battery. */
export function AddVisitDialog({ day, onClose }: { day: string | null; onClose: () => void }) {
  const { t } = useTranslation();
  return (
    <Dialog open={!!day} onClose={onClose} title={t("addVisit.title")}>
      {day && <AddVisitForm day={day} onDone={onClose} />}
    </Dialog>
  );
}

function AddVisitForm({ day, onDone }: { day: string; onDone: () => void }) {
  const { t } = useTranslation();
  const toast = useToast();
  const { data: config } = useConfig();
  const places = [...(usePlaces().data ?? [])].sort((a, b) => a.name.localeCompare(b.name));
  const [choice, setChoice] = useState<string>();
  const [found, setFound] = useState<GeocodeHit | null>(null);
  const [[start, end], setTimes] = useState(() => suggestedTimes(day));

  const selected = choice ?? (places[0] ? String(places[0].id) : "search");
  const spot = selected === "search" ? found : places.find((p) => String(p.id) === selected);
  const from = new Date(start).getTime();
  const to = new Date(end).getTime();
  const add = useMutation({
    meta: { inline: true }, // error shown in the form
    mutationFn: () => api("/visits", { method: "POST", body: { start: from, end: to, lat: spot!.lat, lon: spot!.lon } }),
    onSuccess: () => {
      toast("success", t("addVisit.added"), { label: t("timeline.undo"), run: () => api(`/visits/${from}`, { method: "DELETE" }).then(refreshLocationData) });
      onDone();
    },
  });
  if (places.length === 0 && config && !config.geocoder) return <Notice>{t("addVisit.needPlace")}</Notice>;
  return (
    <form className="space-y-5" onSubmit={(e) => { e.preventDefault(); add.mutate(); }}>
      <p className="text-sm text-muted">{t("addVisit.intro")}</p>
      {add.error && <Notice tone="danger">{add.error.message}</Notice>}
      <Field label={t("addVisit.where")}>
        {(id) => (
          <Select id={id} label={t("addVisit.where")} value={selected} onChange={setChoice} options={[
            ...places.map((p) => ({ value: String(p.id), label: p.name, icon: <PlaceIcon name={p.icon} className="size-4 text-primary" /> })),
            ...(config?.geocoder ? [{ value: "search", label: t("addVisit.elsewhere"), icon: <Search className="size-4 text-subtle" /> }] : []),
          ]} />
        )}
      </Field>
      {selected === "search" && (
        <div className="space-y-2">
          <AddressSearch onPick={setFound} />
          {found && <p className="flex items-center gap-1.5 text-sm text-muted"><MapPin className="size-4 shrink-0 text-primary" aria-hidden /><span className="truncate">{found.address || found.name}</span></p>}
        </div>
      )}
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t("addVisit.arrived")}>{(id) => <Input id={id} type="datetime-local" required value={start} max={inputValue(Date.now())} onChange={(e) => setTimes([e.target.value, end])} />}</Field>
        <Field label={t("addVisit.left")} error={to <= from ? t("addVisit.endsFirst") : undefined}>
          {(id, d) => <Input id={id} aria-describedby={d} type="datetime-local" required value={end} max={inputValue(Date.now())} onChange={(e) => setTimes([start, e.target.value])} />}
        </Field>
      </div>
      <div className="flex justify-end gap-2">
        <Button variant="ghost" onClick={onDone}>{t("common.cancel")}</Button>
        <Button variant="primary" type="submit" loading={add.isPending} disabled={!spot || !(to > from)}>{t("addVisit.add")}</Button>
      </div>
    </form>
  );
}

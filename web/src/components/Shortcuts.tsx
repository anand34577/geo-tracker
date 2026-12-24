import { useEffect } from "react";
import { useNavigate } from "react-router";
import { useTranslation } from "react-i18next";
import { Dialog } from "./ui";

/** Press G, then one of these. */
const jumps: [key: string, path: string, label: string][] = [
  ["m", "/", "nav.map"],
  ["t", "/timeline", "nav.timeline"],
  ["f", "/family", "nav.family"],
  ["i", "/insights", "nav.insights"],
  ["p", "/places", "nav.places"],
  ["a", "/automations", "nav.automations"],
  ["s", "/settings", "nav.settings"],
];
const JUMP_MS = 1200; // how long G waits for the second key

export const searchKeys = navigator.platform.includes("Mac") ? "⌘ K" : "Ctrl K";

/** Keys typed into a field or an open dialog are not shortcuts. */
const busy = (e: KeyboardEvent) =>
  e.metaKey || e.ctrlKey || e.altKey || !!document.querySelector("dialog[open]") || !!(e.target as HTMLElement).closest?.("input, textarea, [contenteditable], [role=combobox], [role=spinbutton]");

/** Handles the global shortcuts and shows the cheat sheet (?). */
export function Shortcuts({ open, onOpenChange }: { open: boolean; onOpenChange: (open: boolean) => void }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  useEffect(() => {
    let pressedG = 0;
    const onKey = (e: KeyboardEvent) => {
      if (busy(e)) return;
      if (e.key === "?") return onOpenChange(true);
      const jump = Date.now() - pressedG < JUMP_MS && jumps.find(([k]) => k === e.key.toLowerCase());
      pressedG = e.key.toLowerCase() === "g" ? Date.now() : 0;
      if (!jump) return;
      e.stopImmediatePropagation(); // "G T" opens the timeline; T alone means "today" there
      navigate(jump[1]);
    };
    window.addEventListener("keydown", onKey, true);
    return () => window.removeEventListener("keydown", onKey, true);
  }, [navigate, onOpenChange]);

  return (
    <Dialog open={open} onClose={() => onOpenChange(false)} title={t("shortcuts.title")}>
      <div className="space-y-5 text-sm">
        <Group title={t("shortcuts.general")} rows={[[searchKeys, t("cmd.title")], ["?", t("shortcuts.title")]]} />
        <Group title={t("nav.pages")} rows={jumps.map(([k, , label]) => [`G ${k.toUpperCase()}`, t(label)])} />
        <Group title={t("nav.timeline")} rows={[["←", t("timeline.prevDay")], ["→", t("timeline.nextDay")], ["T", t("timeline.today")]]} />
      </div>
    </Dialog>
  );
}

function Group({ title, rows }: { title: string; rows: [keys: string, label: string][] }) {
  return (
    <section>
      <h3 className="mb-1.5 text-xs font-medium text-subtle">{title}</h3>
      <dl className="divide-y divide-border rounded-xl border border-border">
        {rows.map(([keys, label]) => (
          <div key={keys} className="flex items-center justify-between gap-3 px-3 py-2">
            <dt>{label}</dt>
            <dd className="flex gap-1">
              {keys.split(" ").map((k) => <kbd key={k} className="min-w-6 rounded-md border border-border-strong bg-surface-2 px-1.5 py-0.5 text-center text-xs font-medium">{k}</kbd>)}
            </dd>
          </div>
        ))}
      </dl>
    </section>
  );
}

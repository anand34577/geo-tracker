import { useMutation } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { api, queryClient, type Visit } from "../../lib/api";
import { useToast } from "../../components/ui";

type VisitPatch = { name?: string; place_id?: number; hidden?: boolean; merge_to?: number; note?: string };

/** Saves a correction to a visit; with `done`, shows a toast that offers to undo it. */
export function useVisitEdit() {
  const { t } = useTranslation();
  const toast = useToast();
  const m = useMutation({
    mutationFn: ({ start, patch }: { start: number; patch: VisitPatch }) => api("/visits", { method: "PATCH", body: { start, ...patch } }),
    onSuccess: () => ["timeline", "insights", "places", "place-visits", "removed", "memories", "visit-search"].forEach((k) => queryClient.invalidateQueries({ queryKey: [k] })),
  });
  return (v: Pick<Visit, "start"> & Partial<Visit>, patch: VisitPatch, done?: string) => {
    // The inverse of this patch, from what the visit looks like now.
    const undo: VisitPatch = {};
    if ("hidden" in patch) undo.hidden = !patch.hidden;
    if ("merge_to" in patch) undo.merge_to = v.merged_to ?? 0;
    if ("name" in patch) undo.name = v.custom_name ?? "";
    if ("note" in patch) undo.note = v.note ?? "";
    if ("place_id" in patch) undo.place_id = v.no_place ? -1 : (v.pinned_place ?? 0);
    m.mutate({ start: v.start, patch }, {
      onSuccess: () => done && toast("success", done, { label: t("timeline.undo"), run: () => m.mutate({ start: v.start, patch: undo }) }),
    });
  };
}

import { useSyncExternalStore } from "react";
import { WifiOff } from "lucide-react";
import { useTranslation } from "react-i18next";

const watch = (changed: () => void) => {
  window.addEventListener("online", changed);
  window.addEventListener("offline", changed);
  return () => {
    window.removeEventListener("online", changed);
    window.removeEventListener("offline", changed);
  };
};

/** Says why nothing updates while the device has no connection. */
export function OfflineBar() {
  const { t } = useTranslation();
  const online = useSyncExternalStore(watch, () => navigator.onLine);
  if (online) return null;
  return (
    <p role="status" className="flex shrink-0 items-center justify-center gap-2 border-b border-warning/40 bg-warning-subtle px-4 py-1.5 text-center text-sm">
      <WifiOff className="size-4 shrink-0 text-warning" aria-hidden />
      {t("common.offline")}
    </p>
  );
}

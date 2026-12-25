import { useEffect } from "react";
import { queryClient, refreshLocationData, type Point } from "./api";

const HIDDEN_MS = 60_000; // a tab in the background this long lets go of its connection
const RETRY_MS = 15_000;

function connect(onOpen: () => void, onDrop: (gone: boolean) => void): EventSource {
  const es = new EventSource("/api/v1/live");
  es.onopen = onOpen;
  // The browser reconnects by itself, except after an error answer (too many tabs, a proxy's 502).
  es.onerror = () => onDrop(es.readyState === EventSource.CLOSED);
  es.addEventListener("point", (e) => {
    const { point } = JSON.parse((e as MessageEvent).data) as { point: Point };
    queryClient.setQueryData(["latest"], point);
    // Only ranges that include the new fix (["points", from, to, user]); history views stay cached.
    queryClient.invalidateQueries({ queryKey: ["points"], predicate: (q) => !q.queryKey[3] && Number(q.queryKey[2]) >= point.ts });
    queryClient.invalidateQueries({ queryKey: ["devices"] });
    queryClient.invalidateQueries({ queryKey: ["stats"] });
  });
  es.addEventListener("timeline", (e) => {
    const { from } = JSON.parse((e as MessageEvent).data) as { from: number };
    // Rebuilt from `from` onward: only own timeline ranges ending after it change.
    queryClient.invalidateQueries({ queryKey: ["timeline"], predicate: (q) => !q.queryKey[3] && Number(q.queryKey[2]) >= from });
    ["places", "place-visits", "insights", "removed", "memories"].forEach((k) => queryClient.invalidateQueries({ queryKey: [k] }));
  });
  es.addEventListener("family", () => {
    queryClient.invalidateQueries({ queryKey: ["family"] });
    queryClient.invalidateQueries({ queryKey: ["groups"] });
  });
  es.addEventListener("export", () => queryClient.invalidateQueries({ queryKey: ["exports"] }));
  es.addEventListener("import", () => {
    queryClient.invalidateQueries({ queryKey: ["imports"] });
    queryClient.invalidateQueries({ queryKey: ["stats"] });
  });
  return es;
}

/**
 * Subscribes to server events for the signed-in user and refreshes cached data.
 * Browsers allow about six connections per server across all tabs, and a live stream holds one for
 * good: background tabs give theirs up, or the seventh tab would never load.
 */
export function useLiveUpdates() {
  useEffect(() => {
    let es: EventSource | null = null;
    let missed = false; // events sent while disconnected are gone: catch up on the next connection
    let retry = 0;
    let hide = 0;
    const stop = () => {
      clearTimeout(retry);
      es?.close();
      es = null;
    };
    const start = () => {
      if (es) return;
      clearTimeout(retry);
      es = connect(
        () => {
          if (missed) refreshLocationData();
          missed = false;
        },
        (gone) => {
          missed = true;
          if (!gone) return;
          stop();
          retry = window.setTimeout(start, RETRY_MS);
        },
      );
    };
    const onVisibility = () => {
      clearTimeout(hide);
      if (!document.hidden) return start();
      hide = window.setTimeout(() => {
        missed = true;
        stop();
      }, HIDDEN_MS);
    };
    // Browsers keep a page you left in memory for "back", with its stream still open.
    const onLeave = () => {
      missed = true;
      clearTimeout(hide);
      stop();
    };
    const onReturn = (e: PageTransitionEvent) => { if (e.persisted) onVisibility(); };
    start();
    onVisibility();
    document.addEventListener("visibilitychange", onVisibility);
    window.addEventListener("pagehide", onLeave);
    window.addEventListener("pageshow", onReturn);
    return () => {
      document.removeEventListener("visibilitychange", onVisibility);
      window.removeEventListener("pagehide", onLeave);
      window.removeEventListener("pageshow", onReturn);
      clearTimeout(hide);
      stop();
    };
  }, []);
}

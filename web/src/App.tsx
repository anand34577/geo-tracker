import { lazy, Suspense, useEffect, useRef, useState } from "react";
import { createBrowserRouter, Link, Navigate, NavLink, Outlet, useLocation, useNavigate, useRouteError } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { BarChart3, CalendarDays, ChevronsUpDown, Keyboard, LogOut, Map as MapIcon, MapPin, Menu, Search, Settings, Share2, ShieldCheck, Users, Zap, type LucideIcon } from "lucide-react";
import { useTranslation } from "react-i18next";
import { api, queryClient, useConfig, useMe, useUser } from "./lib/api";
import { useLiveUpdates } from "./lib/live";
import { useApplyPrefs, useReportTimezone } from "./lib/prefs";
import { useGroups } from "./lib/data";
import { cn, EmptyState, ErrorState, Spinner } from "./components/ui";
import { Popover } from "./components/controls";
import { CommandPalette } from "./components/CommandPalette";
import { Logo } from "./components/Logo";
import { OfflineBar } from "./components/OfflineBar";
import { searchKeys, Shortcuts } from "./components/Shortcuts";
import { Login, Setup } from "./pages/Auth";

// Route-level code splitting: MapLibre only loads with the pages that need it.
const MapPage = lazy(() => import("./pages/MapPage"));
const TimelinePage = lazy(() => import("./pages/TimelinePage"));
const InsightsPage = lazy(() => import("./pages/InsightsPage"));
const RecapPage = lazy(() => import("./pages/RecapPage"));
const PlacesPage = lazy(() => import("./pages/PlacesPage"));
const AutomationsPage = lazy(() => import("./pages/AutomationsPage"));
const SharingPage = lazy(() => import("./pages/SharingPage"));
const FamilyPage = lazy(() => import("./pages/FamilyPage"));
const SettingsPage = lazy(() => import("./pages/SettingsPage"));
const AdminPage = lazy(() => import("./pages/AdminPage"));
const PublicShare = lazy(() => import("./pages/PublicShare"));

export const router = createBrowserRouter([
  { path: "/setup", element: <Setup /> },
  { path: "/login", element: <Login /> },
  { path: "/s/:token", element: <Suspense fallback={<Spinner />}><PublicShare /></Suspense> },
  {
    element: <Protected />,
    errorElement: <RouteError />,
    children: [
      {
        element: <Shell />,
        children: [
          { index: true, element: <MapPage /> },
          { path: "timeline/:date?", element: <TimelinePage /> },
          { path: "insights", element: <InsightsPage /> },
          { path: "insights/recap/:month?", element: <RecapPage /> },
          { path: "places", element: <PlacesPage /> },
          { path: "family", element: <FamilyPage /> },
          { path: "automations", element: <AutomationsPage /> },
          { path: "sharing", element: <SharingPage /> },
          { path: "settings/:tab?", element: <SettingsPage /> },
          { path: "admin/:tab?", element: <AdminPage /> },
          { path: "*", element: <NotFound /> },
        ],
      },
    ],
  },
]);

/** A render crash shows this instead of React Router's developer error page. */
function RouteError() {
  const error = useRouteError();
  return (
    <main className="grid min-h-dvh place-items-center bg-bg p-6">
      <ErrorState error={error} retry={() => window.location.assign("/")} />
    </main>
  );
}

function Protected() {
  const me = useMe();
  const loc = useLocation();
  const setup = useQuery({ queryKey: ["setup"], queryFn: () => api<{ needs_setup: boolean }>("/setup"), enabled: me.data === null });
  if (me.isPending || (me.data === null && setup.isPending)) return <Spinner />;
  if (me.isError) return <ErrorState error={me.error} retry={() => me.refetch()} />;
  if (me.data === null) {
    if (setup.data?.needs_setup) return <Navigate to="/setup" replace />;
    const next = loc.pathname + loc.search;
    return <Navigate to={next === "/" ? "/login" : `/login?next=${encodeURIComponent(next)}`} replace />;
  }
  return <Authed />;
}

function Authed() {
  const user = useUser();
  useApplyPrefs(user.prefs);
  useReportTimezone(user);
  useLiveUpdates();
  useConfig(); // fetch map config alongside the page, not after the lazy map chunk loads
  return <Outlet />;
}

type NavItem = { to: string; icon: LucideIcon; key: string; end?: boolean };
const primaryNav: NavItem[] = [
  { to: "/", icon: MapIcon, key: "nav.map", end: true },
  { to: "/timeline", icon: CalendarDays, key: "nav.timeline" },
  { to: "/family", icon: Users, key: "nav.family" },
  { to: "/insights", icon: BarChart3, key: "nav.insights" },
  { to: "/places", icon: MapPin, key: "nav.places" },
  { to: "/automations", icon: Zap, key: "nav.automations" },
  { to: "/sharing", icon: Share2, key: "nav.sharing" },
];

// The sidebar groups the same items by intent: where you are, what it means, what it can do for you.
const navGroups: { label: string; items: NavItem[] }[] = [
  { label: "nav.groupTrack", items: [primaryNav[0], primaryNav[1], primaryNav[2]] },
  { label: "nav.groupUnderstand", items: [primaryNav[3], primaryNav[4]] },
  { label: "nav.groupAct", items: [primaryNav[5], primaryNav[6]] },
];

function useSignOut() {
  const navigate = useNavigate();
  return async () => {
    await api("/auth/logout", { method: "POST" }).catch(() => {});
    queryClient.clear();
    queryClient.setQueryData(["me"], null);
    navigate("/login");
  };
}

/** Family invitations waiting for an answer; shown as a badge, since nothing else announces them. */
function useInvites(): number {
  const user = useUser();
  return useGroups().data?.filter((g) => g.members.some((m) => m.user_id === user.id && m.status === "invited")).length ?? 0;
}

function InviteBadge({ className }: { className?: string }) {
  const { t } = useTranslation();
  const count = useInvites();
  if (!count) return null;
  return <span className={cn("grid h-5 min-w-5 place-items-center rounded-full bg-primary px-1.5 text-[11px] font-semibold text-primary-fg", className)} aria-label={t("nav.invites", { count })}>{count}</span>;
}

/** Names the browser tab after the page, so several tabs and the history can be told apart. */
function usePageTitle() {
  const { t } = useTranslation();
  const { pathname } = useLocation();
  useEffect(() => {
    const page = [...primaryNav, { to: "/settings", key: "nav.settings" }, { to: "/admin", key: "nav.admin" }].find((n) => (n.to === "/" ? pathname === "/" : pathname.startsWith(n.to)));
    document.title = page ? `${t(page.key)} · GeoTracker` : "GeoTracker";
    return () => { document.title = "GeoTracker"; };
  }, [pathname, t]);
}

function Shell() {
  const { t } = useTranslation();
  const loc = useLocation();
  const fullBleed = loc.pathname === "/" || loc.pathname.startsWith("/timeline") || loc.pathname === "/places";
  const [palette, setPalette] = useState(false);
  const [shortcuts, setShortcuts] = useState(false);
  usePageTitle();
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setPalette((p) => !p);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  return (
    // viewport-fit=cover lets the page run under the status bar and display cutouts; the safe-area
    // padding keeps headers, search and the tab bar out of them (no-op where there are no insets).
    <div className="flex h-dvh pt-[env(safe-area-inset-top)] pr-[env(safe-area-inset-right)] pl-[env(safe-area-inset-left)]">
      <CommandPalette open={palette} onClose={() => setPalette(false)} />
      <Shortcuts open={shortcuts} onOpenChange={setShortcuts} />
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:top-2 focus:left-4 focus:z-50 focus:rounded-lg focus:bg-surface focus:px-3 focus:py-2">
        {t("nav.skip")}
      </a>
      <Sidebar onSearch={() => setPalette(true)} onShortcuts={() => setShortcuts(true)} />
      <div className="flex min-w-0 flex-1 flex-col">
        <OfflineBar />
        <main id="main" className={cn("min-h-0 flex-1", fullBleed ? "relative" : "overflow-y-auto")}>
          <Suspense fallback={<Spinner />}>
            <Outlet />
          </Suspense>
        </main>
        <MobileNav onSearch={() => setPalette(true)} />
      </div>
    </div>
  );
}

function Sidebar({ onSearch, onShortcuts }: { onSearch: () => void; onShortcuts: () => void }) {
  const { t } = useTranslation();
  const user = useUser();
  const signOut = useSignOut();
  const loc = useLocation();
  const accountBtn = useRef<HTMLButtonElement>(null);
  const [menu, setMenu] = useState(false);
  useEffect(() => { setMenu(false); }, [loc.pathname]);

  const item = ({ isActive }: { isActive: boolean }) =>
    cn(
      "group relative flex h-10 items-center gap-3 rounded-lg px-3 text-sm font-medium transition-colors duration-150",
      isActive ? "bg-side-active text-side-fg shadow-[inset_0_0_0_1px_rgb(255_255_255/0.04)]" : "text-side-muted hover:bg-side-hover hover:text-side-fg",
    );
  const indicator = (active: boolean) => <span className={cn("absolute top-2 bottom-2 left-0 w-0.5 rounded-full bg-side-accent transition-opacity", active ? "opacity-100" : "opacity-0")} aria-hidden />;

  return (
    <aside className="hidden w-60 shrink-0 flex-col border-r border-side-border bg-side text-side-fg md:flex">
      <Link to="/" className="flex h-16 shrink-0 items-center gap-2.5 px-5 font-semibold tracking-tight" aria-label="GeoTracker">
        <Logo className="size-8" />
        <span className="text-[15px]">GeoTracker</span>
      </Link>
      <button onClick={onSearch} className="mx-3 mb-2 flex h-9 items-center gap-2.5 rounded-lg border border-side-border px-3 text-sm text-side-muted hover:bg-side-hover hover:text-side-fg">
        <Search className="size-4" aria-hidden />
        <span className="flex-1 text-left">{t("cmd.search")}</span>
        <kbd className="rounded border border-side-border px-1.5 text-[10px]">{searchKeys}</kbd>
      </button>
      <nav aria-label={t("nav.main")} className="flex flex-1 flex-col gap-5 overflow-y-auto px-3 pt-3">
        {navGroups.map((g) => (
          <div key={g.label} className="flex flex-col gap-0.5">
            <p className="px-3 pb-1 text-[11px] font-semibold tracking-wider text-side-muted uppercase">{t(g.label)}</p>
            {g.items.map((n) => (
              <NavLink key={n.to} to={n.to} end={n.end} className={item}>
                {({ isActive }) => (
                  <>
                    {indicator(isActive)}
                    <n.icon className={cn("size-[18px] transition-colors", isActive && "text-side-accent")} aria-hidden />
                    <span className="flex-1">{t(n.key)}</span>
                    {n.to === "/family" && <InviteBadge />}
                  </>
                )}
              </NavLink>
            ))}
          </div>
        ))}
      </nav>
      <div className="flex flex-col gap-0.5 border-t border-side-border px-3 pt-3 pb-3">
        <NavLink to="/settings" className={item}>
          {({ isActive }) => (<>{indicator(isActive)}<Settings className="size-[18px]" aria-hidden />{t("nav.settings")}</>)}
        </NavLink>
        {user.role === "admin" && (
          <NavLink to="/admin" className={item}>
            {({ isActive }) => (<>{indicator(isActive)}<ShieldCheck className="size-[18px]" aria-hidden />{t("nav.admin")}</>)}
          </NavLink>
        )}
        <button
          ref={accountBtn}
          onClick={() => setMenu(!menu)}
          aria-haspopup="menu"
          aria-expanded={menu}
          aria-label={t("nav.account")}
          className="mt-2 flex items-center gap-3 rounded-xl border border-side-border p-2 text-left hover:bg-side-hover"
        >
          <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-primary text-sm font-semibold text-primary-fg shadow-btn" aria-hidden>
            {user.name.slice(0, 1).toUpperCase()}
          </span>
          <span className="min-w-0 flex-1">
            <span className="block truncate text-sm font-medium">{user.name}</span>
            <span className="block truncate text-xs text-side-muted">{user.email}</span>
          </span>
          <ChevronsUpDown className="size-4 text-side-muted" aria-hidden />
        </button>
        <Popover menu={t("nav.account")} anchor={accountBtn} open={menu} onClose={() => setMenu(false)} className="w-56 p-1.5">
          <button role="menuitem" onClick={() => { setMenu(false); onShortcuts(); }} className="flex h-9 w-full items-center gap-2.5 rounded-lg px-3 text-sm text-muted hover:bg-surface-2 hover:text-fg">
            <Keyboard className="size-4" aria-hidden />
            {t("shortcuts.title")}
          </button>
          <button role="menuitem" onClick={signOut} className="flex h-9 w-full items-center gap-2.5 rounded-lg px-3 text-sm text-muted hover:bg-surface-2 hover:text-fg">
            <LogOut className="size-4" aria-hidden />
            {t("nav.signOut")}
          </button>
        </Popover>
      </div>
    </aside>
  );
}

function MobileNav({ onSearch }: { onSearch: () => void }) {
  const { t } = useTranslation();
  const user = useUser();
  const signOut = useSignOut();
  const loc = useLocation();
  const moreBtn = useRef<HTMLButtonElement>(null);
  const [more, setMore] = useState(false);
  useEffect(() => { setMore(false); }, [loc.pathname]);
  const tabs = [primaryNav[0], primaryNav[1], primaryNav[2], primaryNav[3]]; // map, timeline, family, insights
  const moreActive = !tabs.some((n) => (n.end ? loc.pathname === n.to : loc.pathname.startsWith(n.to)));
  const tabClass = (active: boolean) => cn("flex flex-col items-center justify-center gap-1 text-[11px] font-medium", active ? "text-primary" : "text-muted");
  const sheetLink = "flex h-11 items-center gap-3 rounded-lg px-3 text-sm hover:bg-surface-2";
  return (
    // The safe-area inset pads outside the 4rem row: inside a fixed h-16 it squeezed the icons and clipped their tops.
    <nav aria-label={t("nav.main")} className="z-20 shrink-0 border-t border-border bg-surface pb-[env(safe-area-inset-bottom)] md:hidden">
      <div className="grid h-16 grid-cols-5">
        {tabs.map((n) => (
          <NavLink key={n.to} to={n.to} end={n.end} className={({ isActive }) => tabClass(isActive)}>
            <span className="relative">
              <n.icon className="size-5" aria-hidden />
              {n.to === "/family" && <InviteBadge className="absolute -top-2 -right-3 h-4 min-w-4 px-1 text-[10px]" />}
            </span>
            {t(n.key)}
          </NavLink>
        ))}
        <button ref={moreBtn} onClick={() => setMore(!more)} aria-expanded={more} className={tabClass(moreActive || more)}>
          <Menu className="size-5" aria-hidden />
          {t("nav.more")}
        </button>
      </div>
      <Popover anchor={moreBtn} open={more} onClose={() => setMore(false)} align="end" className="w-64 p-1.5">
        <div className="border-b border-border px-3 pt-2 pb-3">
          <p className="truncate font-medium">{user.name}</p>
          <p className="truncate text-sm text-muted">{user.email}</p>
        </div>
        <div className="flex flex-col pt-1.5">
          <button onClick={() => { setMore(false); onSearch(); }} className={sheetLink + " text-left"}><Search className="size-4 text-muted" />{t("cmd.search")}</button>
          <Link to="/places" className={sheetLink}><MapPin className="size-4 text-muted" />{t("nav.places")}</Link>
          <Link to="/automations" className={sheetLink}><Zap className="size-4 text-muted" />{t("nav.automations")}</Link>
          <Link to="/sharing" className={sheetLink}><Share2 className="size-4 text-muted" />{t("nav.sharing")}</Link>
          <Link to="/settings" className={sheetLink}><Settings className="size-4 text-muted" />{t("nav.settings")}</Link>
          {user.role === "admin" && <Link to="/admin" className={sheetLink}><ShieldCheck className="size-4 text-muted" />{t("nav.admin")}</Link>}
          <button onClick={signOut} className={sheetLink + " text-left"}><LogOut className="size-4 text-muted" />{t("nav.signOut")}</button>
        </div>
      </Popover>
    </nav>
  );
}

function NotFound() {
  const { t } = useTranslation();
  return <EmptyState icon={MapPin} title={t("common.notFound")} action={<Link to="/" className="text-sm font-medium text-primary">{t("common.goHome")}</Link>} />;
}

import { ReactNode, useState, useEffect, useLayoutEffect, useRef } from "react";
import { useNavigate, useLocation } from "react-router-dom";
import { useCurrentUser, useLogout } from "../hooks/useAuth";
import { useEngagements } from "../hooks/useEngagements";
import { getSavedTheme, setTheme, type Theme } from "../lib/theme";
import ThemeIcon from "./ThemeIcon";

const SUITE_APPS = [
  { name: "Research", href: null, current: true },
  { name: "Rescore", href: "https://rescore.weilong.dev", current: false },
  { name: "Resolve", href: "https://resolve.weilong.dev", current: false },
  { name: "Result", href: "https://result.weilong.dev", current: false },
] as const;

interface AppShellProps {
  children: ReactNode;
}

function pageTitle(pathname: string): string {
  if (pathname === "/") return "Dashboard";
  if (pathname === "/engagements") return "Manage Engagements";
  if (pathname === "/settings") return "Settings";
  if (pathname.includes("/logs/new")) return "New Log";
  if (pathname.includes("/logs/") && pathname.includes("/edit")) return "Edit Log";
  if (pathname.includes("/logs/")) return "Log Detail";
  if (pathname.includes("/logs")) return "Activity Logs";
  if (pathname.includes("/engagements/")) return "Engagement";
  return "Research";
}

export default function AppShell({ children }: AppShellProps) {
  const { data: user } = useCurrentUser();
  const logout = useLogout();
  const navigate = useNavigate();
  const location = useLocation();
  const { data: engagements } = useEngagements();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [theme, setThemeState] = useState<Theme>(() => getSavedTheme());
  const mobileToggle = useRef<HTMLButtonElement>(null);
  const sidebarHome = useRef<HTMLButtonElement>(null);
  const pageHeading = useRef<HTMLHeadingElement>(null);
  const navRef = useRef<HTMLElement>(null);
  const [indicator, setIndicator] = useState<{ top: number; height: number; visible: boolean }>({
    top: 0,
    height: 0,
    visible: false,
  });

  const toggleTheme = () => {
    const next: Theme = theme === "dark" ? "light" : "dark";
    setTheme(next);
    setThemeState(next);
  };

  useEffect(() => {
    setMobileOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    if (mobileOpen) sidebarHome.current?.focus();
  }, [mobileOpen]);

  const closeMobileNavigation = () => {
    setMobileOpen(false);
    mobileToggle.current?.focus();
  };

  const navigateFromSidebar = (path: string) => {
    if (mobileOpen) {
      setMobileOpen(false);
      pageHeading.current?.focus();
    }
    navigate(path);
  };

  const handleLogout = () => {
    logout.mutate(undefined, {
      onSettled: () => navigate("/login"),
    });
  };

  const currentEngagement = (() => {
    const match = location.pathname.match(/^\/engagements\/(\d+)/);
    if (!match) return null;
    const id = Number(match[1]);
    return engagements?.find((e) => e.id === id) ?? null;
  })();

  const globalNavItems = [
    { label: "Dashboard", path: "/", active: location.pathname === "/" },
    { label: "Engagements", path: "/engagements", active: location.pathname === "/engagements" },
    { label: "Settings", path: "/settings", active: location.pathname === "/settings" },
  ];

  const engagementNavItems: { label: string; path: string; active: boolean }[] = [];
  if (currentEngagement) {
    engagementNavItems.push({
      label: currentEngagement.name,
      path: `/engagements/${currentEngagement.id}`,
      active: location.pathname === `/engagements/${currentEngagement.id}`,
    });
    engagementNavItems.push({
      label: "Activity Logs",
      path: `/engagements/${currentEngagement.id}/logs`,
      active: location.pathname.includes("/logs"),
    });
  }

  useLayoutEffect(() => {
    const updateIndicator = () => {
      const nav = navRef.current;
      const activeEl = nav?.querySelector<HTMLElement>('[aria-current="page"]');
      if (activeEl && activeEl.offsetHeight > 0) {
        setIndicator({ top: activeEl.offsetTop, height: activeEl.offsetHeight, visible: true });
      } else {
        setIndicator((prev) => (prev.visible ? { ...prev, visible: false } : prev));
      }
    };
    updateIndicator();
    window.addEventListener("resize", updateIndicator);
    return () => window.removeEventListener("resize", updateIndicator);
  }, [location.pathname, currentEngagement?.id, mobileOpen]);

  return (
    <div className="min-h-screen flex bg-bg-app">
      {mobileOpen && (
        <div
          className="fixed inset-0 bg-black/50 z-30 md:hidden"
          onClick={closeMobileNavigation}
        />
      )}

      <aside
        id="app-navigation"
        onKeyDown={(event) => {
          if (mobileOpen && event.key === "Escape") {
            event.preventDefault();
            closeMobileNavigation();
          }
        }}
        className={`fixed md:sticky top-0 left-0 h-screen w-64 bg-bg-header text-white flex flex-col z-40 transition-transform duration-200 ${
          mobileOpen ? "visible translate-x-0" : "invisible -translate-x-full md:visible md:translate-x-0"
        }`}
      >
        <div className="flex items-center justify-between px-4 h-16 border-b border-white/10 gap-2">
          <button
            ref={sidebarHome}
            onClick={() => navigateFromSidebar("/")}
            className="flex items-center gap-3 px-1 py-1.5 rounded-lg hover:bg-white/5 transition-colors min-w-0"
          >
            <div className="w-9 h-9 rounded-lg bg-primary text-white flex items-center justify-center shrink-0 shadow-sm">
              <svg className="w-5 h-5" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M12 3l7 3v5c0 5-3 8-7 10-4-2-7-5-7-10V6l7-3z" /><path d="M9 12l2 2 4-4" /></svg>
            </div>
            <div className="text-left min-w-0">
              <div className="font-semibold text-base leading-none tracking-tight text-white truncate">Research</div>
              <div className="text-[10px] text-white/55 uppercase tracking-wider mt-1 truncate">
                Pentest Logging
              </div>
            </div>
          </button>
          <button
            type="button"
            onClick={toggleTheme}
            aria-label={theme === "dark" ? "Switch to light theme" : "Switch to dark theme"}
            title={theme === "dark" ? "Switch to light theme" : "Switch to dark theme"}
            className="w-8 h-8 rounded-lg border border-white/15 bg-white/5 hover:bg-white/15 text-white/80 hover:text-white flex items-center justify-center shrink-0 transition-colors"
          >
            <ThemeIcon theme={theme} />
          </button>
        </div>

        <nav ref={navRef} className="relative flex-1 px-3 py-4 flex flex-col gap-1 overflow-y-auto">
          {indicator.visible && (
            <span
              aria-hidden="true"
              className="pointer-events-none absolute left-3 right-3 top-0 rounded-lg bg-primary shadow-sm"
              style={{
                height: `${indicator.height}px`,
                transform: `translateY(${indicator.top}px)`,
                transition:
                  "transform 200ms cubic-bezier(0.2, 0, 0, 1), height 200ms cubic-bezier(0.2, 0, 0, 1)",
              }}
            />
          )}
          <p className="relative z-10 px-3 text-[10px] uppercase tracking-wider text-white/40 mb-1">
            Menu
          </p>
          {globalNavItems.map((item) => (
            <button
              key={item.path}
              onClick={() => navigateFromSidebar(item.path)}
              aria-current={item.active ? "page" : undefined}
              className={`relative z-10 flex items-center gap-2.5 px-3 py-2 rounded-lg text-sm font-medium transition-colors whitespace-nowrap ${
                item.active
                  ? indicator.visible
                    ? "text-white"
                    : "bg-primary text-white shadow-sm"
                  : "text-white/75 hover:bg-white/10 hover:text-white"
              }`}
            >
              <span className="truncate">{item.label}</span>
            </button>
          ))}

          {engagementNavItems.length > 0 && (
            <>
              <p className="relative z-10 px-3 text-[10px] uppercase tracking-wider text-white/40 mt-4 mb-1">
                Current Engagement
              </p>
              {engagementNavItems.map((item) => (
                <button
                  key={item.path}
                  onClick={() => navigateFromSidebar(item.path)}
                  aria-current={item.active ? "page" : undefined}
                  className={`relative z-10 flex items-center gap-2.5 px-3 py-2 rounded-lg text-sm font-medium transition-colors whitespace-nowrap ${
                    item.active
                      ? indicator.visible
                        ? "text-white"
                        : "bg-primary text-white shadow-sm"
                      : "text-white/75 hover:bg-white/10 hover:text-white"
                  }`}
                >
                  <span className="truncate">{item.label}</span>
                </button>
              ))}
            </>
          )}
        </nav>

        <div className="px-3 py-3 border-t border-white/10">
          <p className="px-1 text-[10px] uppercase tracking-wider text-white/40 mb-2">
            RES Suite
          </p>
          <div className="grid grid-cols-2 gap-1.5">
            {SUITE_APPS.map((app) =>
              app.current ? (
                <span
                  key={app.name}
                  aria-current="true"
                  className="px-2.5 py-1.5 rounded-lg text-xs text-center bg-primary/20 text-white border border-primary/40 font-semibold truncate"
                >
                  {app.name}
                </span>
              ) : (
                <a
                  key={app.name}
                  href={app.href}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="px-2.5 py-1.5 rounded-lg text-xs text-center text-white/70 hover:text-white hover:bg-white/10 border border-white/10 transition-colors truncate"
                >
                  {app.name}
                </a>
              )
            )}
          </div>
        </div>

        <div className="px-3 py-4 border-t border-white/10 flex flex-col gap-1">
          {user && (
            <>
              <div className="flex items-center gap-3 px-3 py-2 rounded-lg">
                <div className="w-7 h-7 rounded-full bg-primary flex items-center justify-center text-xs font-semibold shrink-0">
                  {(user.displayName || "?").charAt(0).toUpperCase()}
                </div>
                <span className="text-sm text-white/90 truncate">{user.displayName}</span>
              </div>
              <button
                onClick={handleLogout}
                disabled={logout.isPending}
                className="flex items-center gap-2.5 px-3 py-2 rounded-lg text-sm font-medium text-white/75 hover:bg-danger hover:text-white transition-colors w-full disabled:opacity-50"
              >
                <svg className="w-4 h-4 shrink-0" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4" /><polyline points="16 17 21 12 16 7" /><line x1="21" y1="12" x2="9" y2="12" /></svg>
                <span>Sign out</span>
              </button>
            </>
          )}
        </div>
      </aside>

      <div className="flex-1 flex flex-col min-w-0">
        <header className="sticky top-0 z-20 bg-bg-canvas border-b border-border-subtle h-16 px-4 md:px-6 flex items-center justify-between gap-3">
          <div className="flex items-center gap-3 min-w-0">
            <button
              ref={mobileToggle}
              type="button"
              aria-label="Toggle navigation"
              aria-expanded={mobileOpen}
              aria-controls="app-navigation"
              onClick={() => setMobileOpen((open) => !open)}
              className="md:hidden text-text-muted hover:text-text-strong p-1"
            >
              <i className="fa-solid fa-bars text-lg"></i>
            </button>
            <h1 ref={pageHeading} tabIndex={-1} className="text-lg font-semibold text-text-strong truncate">
              {pageTitle(location.pathname)}
            </h1>
          </div>
          <div className="hidden sm:flex items-center gap-2 text-sm text-text-muted">
            <i className="fa-regular fa-clock"></i>
            <span>
              {new Date().toLocaleDateString(undefined, {
                weekday: "short",
                month: "short",
                day: "numeric",
              })}
            </span>
          </div>
        </header>

        <main className="flex-1 overflow-y-auto">{children}</main>
      </div>
    </div>
  );
}

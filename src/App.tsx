import { useEffect, useState } from "react";
import { AlertTriangle, Cpu, Gauge, Layers, Moon, Settings, Sun, X } from "lucide-react";
import { DriverTab } from "./components/DriverTab.tsx";
import { OcPanelTab } from "./components/OcPanelTab.tsx";
import type { AppInfo, ProfileId, ProfileSummary } from "./types.ts";

type Theme = "dark" | "light";
type ActiveTab = "mesa" | "r54" | "oc";

export default function App() {
  const [theme, setTheme] = useState<Theme>(() =>
    localStorage.getItem("a75patcher_theme") === "light" ? "light" : "dark",
  );
  const [activeTab, setActiveTab] = useState<ActiveTab>("mesa");
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [info, setInfo] = useState<AppInfo | null>(null);
  const [infoError, setInfoError] = useState<string | null>(null);

  useEffect(() => {
    document.documentElement.setAttribute("data-theme", theme);
    localStorage.setItem("a75patcher_theme", theme);
  }, [theme]);

  useEffect(() => {
    fetch("/api/info")
      .then(async (r) => {
        if (!r.ok) throw new Error(`Server returned ${r.status}`);
        return (await r.json()) as AppInfo;
      })
      .then((data) => {
        setInfo(data);
        setInfoError(null);
      })
      .catch((err: unknown) => {
        setInfoError(err instanceof Error ? err.message : "Failed to load app metadata");
      });
  }, []);

  const handleProfileUpdated = (updated: ProfileSummary) => {
    setInfo((prev) =>
      prev
        ? {
            ...prev,
            profiles: { ...prev.profiles, [updated.id as ProfileId]: updated },
          }
        : prev,
    );
  };

  return (
    <div className="min-h-screen flex flex-col bg-[var(--bg)] text-[var(--fg)]">
      <div className="w-full max-w-4xl mx-auto px-5 py-6 flex-1 flex flex-col gap-4">
        <header className="flex flex-col gap-1.5">
          <div className="flex items-center gap-2.5">
            <h1 className="text-lg sm:text-xl font-bold tracking-tight flex-1">
              A75 Patcher
            </h1>
            <span className="text-[11px] font-mono text-[var(--muted)] hidden sm:inline">
              com.driver.patcher
            </span>
            <button
              type="button"
              onClick={() => setTheme(theme === "dark" ? "light" : "dark")}
              className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-md text-xs font-medium border border-[var(--border)] bg-[var(--panel)] hover:bg-[var(--select-bg)] cursor-pointer"
              aria-label="Toggle theme"
            >
              {theme === "dark" ? <Sun className="w-3.5 h-3.5" /> : <Moon className="w-3.5 h-3.5" />}
              <span>{theme === "dark" ? "Light" : "Dark"}</span>
            </button>
            <button
              type="button"
              onClick={() => setSettingsOpen(true)}
              className="inline-flex items-center justify-center p-1.5 rounded-md border border-[var(--border)] bg-[var(--panel)] hover:bg-[var(--select-bg)] cursor-pointer"
              aria-label="Settings"
            >
              <Settings className="w-4 h-4" />
            </button>
          </div>
          <p className="text-xs sm:text-sm text-[var(--muted)] leading-relaxed">
            INOI A75 Elegance (MT6789 / Mali-G57 MC2) — Mesa PanVK, Mali r54p1, and OFox FT8725 OC Panel patcher.
          </p>
        </header>

        {/* 3 Main Tabs: Mesa | R54 | OC Panel */}
        <nav className="grid grid-cols-3 border-b border-[var(--border)]">
          {(
            [
              { id: "mesa", label: "Mesa", icon: Layers },
              { id: "r54", label: "R54", icon: Cpu },
              { id: "oc", label: "OC Panel", icon: Gauge },
            ] as const
          ).map(({ id, label, icon: Icon }) => {
            const active = activeTab === id;
            return (
              <button
                key={id}
                type="button"
                onClick={() => setActiveTab(id)}
                className={`inline-flex items-center justify-center gap-1.5 px-3 py-2.5 text-xs sm:text-sm font-semibold border-b-2 transition-colors cursor-pointer -mb-px ${
                  active
                    ? "border-[var(--accent)] text-[var(--fg)]"
                    : "border-transparent text-[var(--muted)] hover:text-[var(--fg)]"
                }`}
              >
                <Icon className="w-4 h-4" />
                <span>{label}</span>
              </button>
            );
          })}
        </nav>

        {infoError && activeTab !== "oc" && (
          <div className="rounded-lg border border-[var(--warn-border)] bg-[var(--warn-bg)] text-[var(--warn-fg)] px-3.5 py-2.5 text-xs flex items-center gap-2">
            <AlertTriangle className="w-4 h-4 shrink-0" />
            <span>Failed to load metadata: {infoError}</span>
          </div>
        )}

        <main className="flex-1 flex flex-col">
          {activeTab === "mesa" && info && (
            <DriverTab
              profile={info.profiles.mesa}
              compressors={info.compressors}
              onProfileUpdated={handleProfileUpdated}
            />
          )}
          {activeTab === "r54" && info && (
            <DriverTab
              profile={info.profiles.r54}
              compressors={info.compressors}
              onProfileUpdated={handleProfileUpdated}
            />
          )}
          {activeTab === "oc" && <OcPanelTab />}
        </main>

        <footer className="pt-2 border-t border-[var(--border)] flex flex-wrap items-center justify-between gap-2 text-xs text-[var(--muted)] font-mono">
          <span>inoi-mesa · inoi-r54 · FT8725</span>
          <span>A75 Patcher · com.driver.patcher</span>
        </footer>
      </div>

      {settingsOpen && (
        <div
          className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4"
          onClick={() => setSettingsOpen(false)}
        >
          <div
            className="w-full max-w-md rounded-xl border border-[var(--border)] bg-[var(--panel)] p-5 flex flex-col gap-4"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <h2 className="text-base font-bold">Settings</h2>
              <button
                type="button"
                onClick={() => setSettingsOpen(false)}
                className="text-[var(--muted)] hover:text-[var(--fg)] cursor-pointer"
                aria-label="Close settings"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <div>
              <p className="text-xs font-semibold mb-2">Theme</p>
              <div className="flex gap-2">
                {(["dark", "light"] as const).map((m) => (
                  <button
                    key={m}
                    type="button"
                    onClick={() => setTheme(m)}
                    className={`px-3.5 py-1.5 rounded-lg text-xs font-semibold border capitalize cursor-pointer ${
                      theme === m
                        ? "bg-[var(--accent)] text-[var(--accent-fg)] border-[var(--accent)]"
                        : "bg-[var(--entry-bg)] text-[var(--fg)] border-[var(--border)]"
                    }`}
                  >
                    {m}
                  </button>
                ))}
              </div>
            </div>
            <div className="rounded-lg border border-[var(--border)] bg-[var(--entry-bg)] p-3 text-xs text-[var(--muted)] leading-relaxed flex flex-col gap-1">
              <p className="font-bold text-[var(--fg)] flex items-center gap-1.5">
                <AlertTriangle className="w-3.5 h-3.5 text-[var(--warn-fg)]" />
                <span>GitHub Secrets Signing</span>
              </p>
              <p>
                Workflows <code className="font-mono">android-apk.yml</code> and <code className="font-mono">publish.yml</code> read <code className="font-mono">KEYSTORE_BASE64</code>, <code className="font-mono">KEYSTORE_PASSWORD</code>, <code className="font-mono">KEY_ALIAS</code>, and <code className="font-mono">KEY_PASSWORD</code> to sign <code className="font-mono">A75-Patcher.apk</code> (<code className="font-mono">com.driver.patcher</code>).
              </p>
            </div>
            <div className="flex justify-end">
              <button
                type="button"
                onClick={() => setSettingsOpen(false)}
                className="px-4 py-1.5 rounded-lg text-xs font-semibold border border-[var(--border)] bg-[var(--entry-bg)] cursor-pointer"
              >
                Close
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

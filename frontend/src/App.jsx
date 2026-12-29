import { useCallback, useState } from 'react';
import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { ToastProvider } from './components/ui/Toast';
import { useToast } from './components/ui/toastContext';
import { ThemeProvider } from './components/ui/ThemeProvider';
import { Sidebar } from './components/layout/Sidebar';
import { TopNavbar } from './components/layout/TopNavbar';
import { useBotStream } from './hooks/useBotStream';
import { DashboardPage } from './pages/DashboardPage';
import { HistoryPage } from './pages/HistoryPage';
import { SuggestionsPage } from './pages/SuggestionsPage';
import { ApprovalsPage } from './pages/ApprovalsPage';
import { ContactsPage } from './pages/ContactsPage';
import { SettingsPage } from './pages/SettingsPage';
import { ProfilePage } from './pages/ProfilePage';
import { CredentialsPage } from './pages/CredentialsPage';

function BotWorkspaceShell() {
  const toast = useToast();
  const [mobileNavOpen, setMobileNavOpen] = useState(false);

  const handleApplicationEvent = useCallback(
    (evt) => {
      if (!evt || !evt.outcome) return;
      const scoreSuffix = evt.score > 0 ? ` (${evt.score}%)` : '';
      const jobLabel = evt.company ? `${evt.title} at ${evt.company}` : evt.title;

      if (evt.outcome === 'APPLIED') {
        toast.success(`Applied on ${evt.platform}${scoreSuffix}`, jobLabel);
      } else if (evt.outcome === 'MANUAL_REQUIRED') {
        toast.warning(
          `Manual action needed · ${evt.platform}`,
          evt.reason ? `${jobLabel} — ${evt.reason}` : jobLabel,
        );
      } else if (evt.outcome === 'BLOCKED') {
        toast.warning(
          `Skipped ${evt.platform}`,
          evt.reason || 'Sign-in or verification required.',
        );
      } else if (evt.outcome === 'SUGGESTED') {
        toast.info(
          `Manual apply saved · ${evt.platform}${scoreSuffix}`,
          jobLabel,
        );
      } else if (evt.outcome === 'COMPLETED') {
        toast.info('Automation cycle completed', evt.reason || 'Finished scanning configured pages.');
      } else if (evt.outcome === 'BOT_ERROR') {
        toast.error('Automation stopped', evt.reason || 'Unexpected browser session error.');
      }
    },
    [toast],
  );

  const { metrics, aiStatus, logs, refreshAll, refreshRuntime, patchMetrics } =
    useBotStream(handleApplicationEvent);

  return (
    <BrowserRouter>
      <div className="min-h-screen flex bg-slate-50 text-zinc-950 dark:bg-[#09090b] dark:text-zinc-50 transition-colors duration-150">
        <Sidebar
          metrics={metrics}
          mobileOpen={mobileNavOpen}
          onClose={() => setMobileNavOpen(false)}
        />
        <div className="flex-1 min-w-0 flex flex-col">
          <TopNavbar
            aiStatus={aiStatus}
            metrics={metrics}
            onOpenMobileNav={() => setMobileNavOpen(true)}
          />
          <main className="flex-1 p-4 md:p-6 max-w-[1440px] w-full mx-auto">
            <Routes>
              <Route
                path="/"
                element={
                  <DashboardPage
                    metrics={metrics}
                    logs={logs}
                    refreshAll={refreshAll}
                    refreshRuntime={refreshRuntime}
                    patchMetrics={patchMetrics}
                  />
                }
              />
              <Route path="/history" element={<HistoryPage metrics={metrics} />} />
              <Route path="/suggestions" element={<SuggestionsPage refreshAll={refreshAll} />} />
              <Route path="/approvals" element={<ApprovalsPage metrics={metrics} refreshAll={refreshAll} />} />
              <Route path="/contacts" element={<ContactsPage />} />
              <Route path="/settings" element={<SettingsPage refreshAll={refreshAll} />} />
              <Route path="/profile" element={<ProfilePage />} />
              <Route path="/credentials" element={<CredentialsPage />} />
            </Routes>
          </main>
        </div>
      </div>
    </BrowserRouter>
  );
}

export default function App() {
  return (
    <ThemeProvider>
      <ToastProvider>
        <BotWorkspaceShell />
      </ToastProvider>
    </ThemeProvider>
  );
}

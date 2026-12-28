import { useState } from 'react';
import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { ToastProvider } from './components/ui/Toast';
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

export default function App() {
  const { metrics, aiStatus, logs, refreshAll } = useBotStream();
  const [mobileNavOpen, setMobileNavOpen] = useState(false);

  return (
    <ThemeProvider>
      <ToastProvider>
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
                  <Route path="/" element={<DashboardPage metrics={metrics} logs={logs} refreshAll={refreshAll} />} />
                  <Route path="/history" element={<HistoryPage />} />
                  <Route path="/suggestions" element={<SuggestionsPage refreshAll={refreshAll} />} />
                  <Route path="/approvals" element={<ApprovalsPage refreshAll={refreshAll} />} />
                  <Route path="/contacts" element={<ContactsPage />} />
                  <Route path="/settings" element={<SettingsPage refreshAll={refreshAll} />} />
                  <Route path="/profile" element={<ProfilePage />} />
                  <Route path="/credentials" element={<CredentialsPage />} />
                </Routes>
              </main>
            </div>
          </div>
        </BrowserRouter>
      </ToastProvider>
    </ThemeProvider>
  );
}

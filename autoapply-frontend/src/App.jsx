import { BrowserRouter, Route, Routes } from 'react-router-dom';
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

  return (
    <BrowserRouter>
      <div className="min-h-screen flex bg-[#0a0e1a] text-[#f1f5f9]">
        <Sidebar metrics={metrics} />
        <main className="flex-1 min-w-0 p-5 md:p-6 overflow-y-auto">
          <TopNavbar aiStatus={aiStatus} metrics={metrics} />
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
    </BrowserRouter>
  );
}

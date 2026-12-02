import type { ReactNode } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { Layout } from './components/Layout';
import { loadAuthToken } from './lib/auth';
import { ApiKeysPage } from './pages/ApiKeysPage';
import { FailedJobsPage } from './pages/FailedJobsPage';
import { JobDetailsPage } from './pages/JobDetailsPage';
import { JobsExplorerPage } from './pages/JobsExplorerPage';
import { LoginPage } from './pages/LoginPage';
import { OverviewPage } from './pages/OverviewPage';
import { QueueMonitorPage } from './pages/QueueMonitorPage';
import { ReportStudioPage } from './pages/ReportStudioPage';
import { SettingsPage } from './pages/SettingsPage';
import { WorkerMonitorPage } from './pages/WorkerMonitorPage';

function RequireAuth({ children }: { children: ReactNode }) {
  const token = loadAuthToken();
  if (!token) {
    return <Navigate to="/login" replace />;
  }
  return <Layout>{children}</Layout>;
}

export function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/" element={<RequireAuth><ReportStudioPage /></RequireAuth>} />
        <Route path="/overview" element={<RequireAuth><OverviewPage /></RequireAuth>} />
        <Route path="/jobs" element={<RequireAuth><JobsExplorerPage /></RequireAuth>} />
        <Route path="/jobs/:id" element={<RequireAuth><JobDetailsPage /></RequireAuth>} />
        <Route path="/workers" element={<RequireAuth><WorkerMonitorPage /></RequireAuth>} />
        <Route path="/failed" element={<RequireAuth><FailedJobsPage /></RequireAuth>} />
        <Route path="/queues" element={<RequireAuth><QueueMonitorPage /></RequireAuth>} />
        <Route path="/api-keys" element={<RequireAuth><ApiKeysPage /></RequireAuth>} />
        <Route path="/settings" element={<RequireAuth><SettingsPage /></RequireAuth>} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </BrowserRouter>
  );
}

export default App;

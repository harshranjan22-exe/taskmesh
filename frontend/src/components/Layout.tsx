import { useState, type ReactNode } from 'react';
import { NavLink, useNavigate } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  Cpu,
  FileSpreadsheet,
  KeyRound,
  Layers,
  ListChecks,
  LogOut,
  Menu,
  Server,
  Settings,
  X,
} from 'lucide-react';
import { clearAuthSession, loadCurrentUser } from '../lib/auth';
import { useRealtimeEvents } from '../lib/useRealtimeEvents';

const NAV_ITEMS = [
  { to: '/', label: 'Automation Studio', icon: FileSpreadsheet, end: true },
  { to: '/jobs', label: 'Jobs Explorer', icon: ListChecks },
  { to: '/overview', label: 'System Overview', icon: Activity },
  { to: '/workers', label: 'Worker Monitor', icon: Server },
  { to: '/failed', label: 'Failed Jobs', icon: AlertTriangle },
  { to: '/queues', label: 'Queue Monitor', icon: Layers },
  { to: '/api-keys', label: 'API Keys', icon: KeyRound },
  { to: '/settings', label: 'Settings', icon: Settings },
];

export function Layout({ children }: { children: ReactNode }) {
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const navigate = useNavigate();
  const user = loadCurrentUser();
  const { connected: sseConnected } = useRealtimeEvents();

  function handleSignOut() {
    clearAuthSession();
    navigate('/login', { replace: true });
  }

  const navContent = (
    <nav className="space-y-1 px-3 py-4">
      {NAV_ITEMS.map((item) => {
        const Icon = item.icon;
        return (
          <NavLink
            key={item.to}
            to={item.to}
            end={item.end}
            onClick={() => setMobileNavOpen(false)}
            className={({ isActive }) =>
              `flex items-center gap-2.5 rounded-md px-3 py-2 text-sm font-medium transition-colors ${
                isActive
                  ? 'bg-slate-900 text-white'
                  : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
              }`
            }
          >
            <Icon className="h-4 w-4 shrink-0" />
            <span>{item.label}</span>
          </NavLink>
        );
      })}
    </nav>
  );

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900 lg:flex">
      {/* Desktop Sidebar */}
      <aside className="hidden w-60 shrink-0 border-r border-slate-200 bg-white lg:flex lg:flex-col">
        <div className="flex h-14 items-center gap-2.5 border-b border-slate-200 px-5">
          <Cpu className="h-5 w-5 text-slate-900" />
          <span className="text-base font-semibold tracking-tight text-slate-900">TaskMesh</span>
          <span
            title={sseConnected ? 'Real-time SSE connected' : 'Connecting real-time stream'}
            className={`ml-auto inline-flex items-center gap-1 rounded-full px-2 py-0.5 font-mono text-[10px] font-medium ${
              sseConnected ? 'bg-emerald-50 text-emerald-700' : 'bg-slate-100 text-slate-500'
            }`}
          >
            <span className={`h-1.5 w-1.5 rounded-full ${sseConnected ? 'bg-emerald-500' : 'bg-slate-400'}`} />
            {sseConnected ? 'Live' : 'Sync'}
          </span>
        </div>
        {navContent}
        <div className="mt-auto border-t border-slate-200 p-4">
          {user && (
            <div className="mb-3">
              <div className="truncate text-xs font-semibold text-slate-900">{user.name}</div>
              <div className="truncate text-[11px] text-slate-500">{user.email}</div>
            </div>
          )}
          <button
            type="button"
            onClick={handleSignOut}
            className="inline-flex w-full items-center justify-center gap-1.5 rounded-md border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
          >
            <LogOut className="h-3.5 w-3.5" />
            Sign Out
          </button>
        </div>
      </aside>

      {/* Mobile Topbar */}
      <header className="flex h-14 items-center justify-between border-b border-slate-200 bg-white px-4 lg:hidden">
        <div className="flex items-center gap-2">
          <Cpu className="h-5 w-5 text-slate-900" />
          <span className="text-base font-semibold text-slate-900">TaskMesh</span>
        </div>
        <button
          type="button"
          onClick={() => setMobileNavOpen((prev) => !prev)}
          className="rounded-md p-1.5 text-slate-600 hover:bg-slate-100"
        >
          {mobileNavOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
        </button>
      </header>

      {mobileNavOpen && (
        <div className="border-b border-slate-200 bg-white lg:hidden">
          {navContent}
          <div className="border-t border-slate-100 px-4 py-3">
            <button
              type="button"
              onClick={handleSignOut}
              className="inline-flex items-center gap-1.5 text-xs font-medium text-slate-700"
            >
              <LogOut className="h-3.5 w-3.5" />
              Sign Out
            </button>
          </div>
        </div>
      )}

      {/* Main Content */}
      <main className="flex-1 overflow-x-hidden">
        <div className="mx-auto max-w-7xl px-4 py-6 sm:px-6 lg:px-8">{children}</div>
      </main>
    </div>
  );
}

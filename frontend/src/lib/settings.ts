export interface AppSettings {
  apiBaseUrl: string;
  autoRefreshMs: number;
  defaultPageSize: number;
}

const STORAGE_KEY = 'taskmesh.ui.settings';

const ENV_API_BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? '').trim().replace(/\/+$/, '');

const DEFAULT_SETTINGS: AppSettings = {
  apiBaseUrl: ENV_API_BASE_URL,
  autoRefreshMs: 5000,
  defaultPageSize: 20,
};

export function loadSettings(): AppSettings {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) {
      return DEFAULT_SETTINGS;
    }
    const parsed = JSON.parse(raw) as Partial<AppSettings>;
    return {
      apiBaseUrl:
        typeof parsed.apiBaseUrl === 'string' && parsed.apiBaseUrl.trim().length > 0
          ? parsed.apiBaseUrl.trim().replace(/\/+$/, '')
          : ENV_API_BASE_URL,
      autoRefreshMs: typeof parsed.autoRefreshMs === 'number' ? parsed.autoRefreshMs : 5000,
      defaultPageSize: typeof parsed.defaultPageSize === 'number' ? parsed.defaultPageSize : 20,
    };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

export function saveSettings(settings: AppSettings): AppSettings {
  const sanitized: AppSettings = {
    apiBaseUrl: settings.apiBaseUrl.trim().replace(/\/+$/, ''),
    autoRefreshMs: settings.autoRefreshMs,
    defaultPageSize: settings.defaultPageSize,
  };
  localStorage.setItem(STORAGE_KEY, JSON.stringify(sanitized));
  return sanitized;
}

export function resetSettings(): AppSettings {
  localStorage.removeItem(STORAGE_KEY);
  return DEFAULT_SETTINGS;
}

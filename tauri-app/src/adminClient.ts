import {
  getOrCreateDeviceId,
  loadNotificationPreferences,
  type NotificationPreferences,
} from "./notifications";

export interface RemoteConfig {
  activeTheme: string;
  announcementBanner: string;
  announcementEnabled: boolean;
  maintenanceMode: boolean;
  maintenanceMessage: string;
  defaultQuality: string;
  liquidGlassDefault: boolean;
  romanizeDefault: boolean;
  spotifyWebLoginEnabled: boolean;
  otaEnabled: boolean;
  autoUpdateCheck: boolean;
  minVersion: string;
  latestVersion: string;
}

export interface RemoteNotification {
  id: string;
  title: string;
  body: string;
  category: keyof NotificationPreferences;
  deepLink: string | null;
  targetDeviceId: string | null;
  createdAt: string;
}

export interface ClientStatePayload {
  config: RemoteConfig;
  notifications: RemoteNotification[];
  serverTime: string;
}

const ADMIN_URL_KEY = "softify.admin.apiUrl.v1";
const INBOX_KEY = "softify.notifications.inbox.v1";
const UNREAD_KEY = "softify.notifications.unread.v1";
const DEFAULT_ADMIN_API_URL =
  (import.meta.env.VITE_ADMIN_API_URL as string | undefined) ||
  "https://softify-admin-theta.vercel.app";

export function loadStoredNotifications(): RemoteNotification[] {
  try {
    const raw = localStorage.getItem(INBOX_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function saveStoredNotifications(items: RemoteNotification[]): void {
  try {
    localStorage.setItem(INBOX_KEY, JSON.stringify(items.slice(0, 100)));
  } catch {
    // ignore
  }
}

export function loadUnreadIds(): Set<string> {
  try {
    const raw = localStorage.getItem(UNREAD_KEY);
    if (!raw) return new Set();
    const parsed = JSON.parse(raw);
    return new Set(Array.isArray(parsed) ? parsed : []);
  } catch {
    return new Set();
  }
}

export function saveUnreadIds(ids: Set<string>): void {
  try {
    localStorage.setItem(UNREAD_KEY, JSON.stringify(Array.from(ids)));
  } catch {
    // ignore
  }
}

export function getAdminApiUrl(): string {
  try {
    const saved = localStorage.getItem(ADMIN_URL_KEY);
    if (saved && saved.trim().startsWith("http")) return saved.trim().replace(/\/+$/, "");
  } catch {
    // ignore storage errors
  }
  return DEFAULT_ADMIN_API_URL.replace(/\/+$/, "");
}

export async function registerDeviceWithAdmin(displayName: string): Promise<void> {
  const base = getAdminApiUrl();
  const deviceId = getOrCreateDeviceId();
  const preferences = loadNotificationPreferences();
  try {
    await fetch(`${base}/api/client/register`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        deviceId,
        displayName: displayName || "Listener",
        appVersion: "5.0.0",
        platform: navigator.platform || "linux",
        preferences,
      }),
    });
  } catch {
    // Admin server is optional / offline; silently skip.
  }
}

export async function pollAdminClientState(): Promise<ClientStatePayload | null> {
  const base = getAdminApiUrl();
  const deviceId = getOrCreateDeviceId();
  try {
    const qs = new URLSearchParams({ deviceId });
    const res = await fetch(`${base}/api/client/state?${qs.toString()}`);
    if (!res.ok) return null;
    const payload = (await res.json()) as ClientStatePayload;
    const prefs = loadNotificationPreferences();
    payload.notifications = (payload.notifications || []).filter((n) => {
      if (n.category === "newReleases") return prefs.newReleases;
      if (n.category === "appUpdates") return prefs.appUpdates;
      if (n.category === "announcements") return prefs.announcements;
      return true;
    });
    return payload;
  } catch {
    return null;
  }
}

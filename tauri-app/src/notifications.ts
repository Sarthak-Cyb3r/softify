export interface NotificationPreferences {
  newReleases: boolean;
  appUpdates: boolean;
  announcements: boolean;
}

export interface NotificationDeviceState {
  deviceId: string;
  pushToken: string | null;
  localReady: boolean;
  remoteDeliveryAvailable: boolean;
  remoteDeliveryNote: string;
  preferences: NotificationPreferences;
}

export type DeepLinkTarget =
  | { route: "home" }
  | { route: "search" }
  | { route: "library" }
  | { route: "artist"; artistName: string };

const DEVICE_ID_KEY = "softify.notifications.deviceId.v1";
const PREFS_KEY = "softify.notifications.prefs.v1";

const DEFAULT_PREFERENCES: NotificationPreferences = {
  newReleases: true,
  appUpdates: true,
  announcements: false,
};

function generateDeviceId(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  const part = () => Math.floor(Math.random() * 0xffffffff).toString(16).padStart(8, "0");
  return `sfy-${part()}-${part()}-${part()}`;
}

export function getOrCreateDeviceId(): string {
  try {
    const existing = localStorage.getItem(DEVICE_ID_KEY);
    if (existing && existing.trim().length > 0) {
      return existing;
    }
    const created = generateDeviceId();
    localStorage.setItem(DEVICE_ID_KEY, created);
    return created;
  } catch {
    return generateDeviceId();
  }
}

export function loadNotificationPreferences(): NotificationPreferences {
  try {
    const raw = localStorage.getItem(PREFS_KEY);
    if (!raw) return { ...DEFAULT_PREFERENCES };
    const parsed = JSON.parse(raw) as Partial<NotificationPreferences>;
    return {
      newReleases:
        typeof parsed.newReleases === "boolean"
          ? parsed.newReleases
          : DEFAULT_PREFERENCES.newReleases,
      appUpdates:
        typeof parsed.appUpdates === "boolean"
          ? parsed.appUpdates
          : DEFAULT_PREFERENCES.appUpdates,
      announcements:
        typeof parsed.announcements === "boolean"
          ? parsed.announcements
          : DEFAULT_PREFERENCES.announcements,
    };
  } catch {
    return { ...DEFAULT_PREFERENCES };
  }
}

export function saveNotificationPreferences(prefs: NotificationPreferences): NotificationPreferences {
  try {
    localStorage.setItem(PREFS_KEY, JSON.stringify(prefs));
  } catch {
    // ignore storage errors
  }
  return prefs;
}

export function getNotificationDeviceState(): NotificationDeviceState {
  return {
    deviceId: getOrCreateDeviceId(),
    pushToken: null,
    localReady: true,
    remoteDeliveryAvailable: false,
    remoteDeliveryNote:
      "Preferences and device registration are ready locally. Remote push delivery will activate once connected to the future Softify admin dashboard.",
    preferences: loadNotificationPreferences(),
  };
}

/**
 * Parses deep links such as:
 * - softify://home
 * - softify://search
 * - softify://library
 * - softify://artist/<name>
 */
export function parseDeepLink(rawUrl: string): DeepLinkTarget | null {
  const trimmed = rawUrl.trim();
  if (!trimmed.toLowerCase().startsWith("softify://")) {
    return null;
  }
  const rest = trimmed.slice("softify://".length).replace(/^\/+/, "");
  const [segment, ...tail] = rest.split("/");
  const head = (segment ?? "").toLowerCase();

  if (head === "home" || head === "") {
    return { route: "home" };
  }
  if (head === "search") {
    return { route: "search" };
  }
  if (head === "library") {
    return { route: "library" };
  }
  if (head === "artist") {
    const rawName = tail.join("/").trim();
    if (!rawName) return null;
    try {
      const decoded = decodeURIComponent(rawName).trim();
      return decoded ? { route: "artist", artistName: decoded } : null;
    } catch {
      return { route: "artist", artistName: rawName };
    }
  }
  return null;
}

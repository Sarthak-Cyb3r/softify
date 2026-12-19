import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";

const STATE_PATH = "/tmp/softify-admin-state.json";
const ADMIN_PASSWORD = process.env.SOFTIFY_ADMIN_PASSWORD || "";
const FIREBASE_DB_URL = (process.env.FIREBASE_DATABASE_URL || "").replace(/\/+$/, "");
const FIREBASE_AUTH_SECRET = process.env.FIREBASE_AUTH_SECRET || "";
const SESSION_TTL_MS = 24 * 60 * 60 * 1000;

const DEFAULT_STATE = {
  devices: {},
  notifications: [],
  config: {
    activeTheme: "default",
    announcementBanner: "",
    announcementEnabled: false,
    maintenanceMode: false,
    maintenanceMessage: "Softify is taking a quick cozy break for maintenance. We'll be right back!",
    defaultQuality: "high",
    liquidGlassDefault: false,
    romanizeDefault: false,
    spotifyWebLoginEnabled: true,
    otaEnabled: true,
    autoUpdateCheck: true,
    minVersion: "5.0.0",
    latestVersion: "5.0.0",
  },
  otaManifest: {
    version: "5.0.0",
    notes: "Cozy Obsidian release with live notifications and maintenance control.",
    url: "",
    sha256: "",
    mandatory: false,
    publishedAt: new Date().toISOString(),
  },
  logs: [],
};

function firebaseEndpoint() {
  if (!FIREBASE_DB_URL) return null;
  const auth = FIREBASE_AUTH_SECRET ? `?auth=${encodeURIComponent(FIREBASE_AUTH_SECRET)}` : "";
  return `${FIREBASE_DB_URL}/softify_admin_state.json${auth}`;
}

function normalizeState(parsed) {
  return {
    devices: parsed?.devices && typeof parsed.devices === "object" ? parsed.devices : {},
    notifications: Array.isArray(parsed?.notifications) ? parsed.notifications : [],
    config: { ...DEFAULT_STATE.config, ...(parsed?.config || {}) },
    otaManifest: { ...DEFAULT_STATE.otaManifest, ...(parsed?.otaManifest || {}) },
    logs: Array.isArray(parsed?.logs) ? parsed.logs : [],
  };
}

async function loadState() {
  const fbUrl = firebaseEndpoint();
  if (fbUrl) {
    try {
      const resp = await fetch(fbUrl);
      if (resp.ok) {
        const parsed = await resp.json();
        if (parsed && typeof parsed === "object") return normalizeState(parsed);
        return structuredClone(DEFAULT_STATE);
      }
    } catch {
      // fall through to /tmp fallback
    }
  }
  try {
    if (!fs.existsSync(STATE_PATH)) return structuredClone(DEFAULT_STATE);
    return normalizeState(JSON.parse(fs.readFileSync(STATE_PATH, "utf8")));
  } catch {
    return structuredClone(DEFAULT_STATE);
  }
}

async function saveState(state) {
  try {
    fs.writeFileSync(STATE_PATH, JSON.stringify(state));
  } catch {
    // ignore read-only fs errors
  }
  const fbUrl = firebaseEndpoint();
  if (fbUrl) {
    try {
      await fetch(fbUrl, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(state),
      });
    } catch {
      // ignore transient network errors
    }
  }
}

function addLog(state, type, message) {
  state.logs.unshift({
    id: crypto.randomUUID(),
    type,
    message,
    at: new Date().toISOString(),
  });
  if (state.logs.length > 150) state.logs.length = 150;
}

function sendJson(res, status, data) {
  res.statusCode = status;
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Access-Control-Allow-Origin", "*");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
  res.setHeader("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
  res.end(JSON.stringify(data));
}

function signToken() {
  const exp = Date.now() + SESSION_TTL_MS;
  const payload = String(exp);
  const sig = crypto.createHmac("sha256", ADMIN_PASSWORD).update(payload).digest("hex");
  return `${payload}.${sig}`;
}

function verifyToken(token) {
  if (!ADMIN_PASSWORD || !token || !token.includes(".")) return false;
  const [expStr, sig] = token.split(".");
  const exp = Number(expStr);
  if (!Number.isFinite(exp) || exp < Date.now()) return false;
  const expected = crypto.createHmac("sha256", ADMIN_PASSWORD).update(expStr).digest("hex");
  const a = Buffer.from(sig || "", "utf8");
  const b = Buffer.from(expected, "utf8");
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

function safeEqualPassword(input) {
  if (!ADMIN_PASSWORD) return false;
  const a = Buffer.from(String(input || ""), "utf8");
  const b = Buffer.from(ADMIN_PASSWORD, "utf8");
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

async function readBody(req) {
  if (req.body && typeof req.body === "object") return req.body;
  if (typeof req.body === "string") {
    return req.body.trim() ? JSON.parse(req.body) : {};
  }
  return new Promise((resolve, reject) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      try {
        const raw = Buffer.concat(chunks).toString("utf8").trim();
        resolve(raw ? JSON.parse(raw) : {});
      } catch {
        reject(new Error("Invalid JSON"));
      }
    });
    req.on("error", reject);
  });
}

export default async function handler(req, res) {
  const url = new URL(req.url || "/", `https://${req.headers.host || "localhost"}`);
  const pathname = url.pathname;
  const method = req.method || "GET";

  if (method === "OPTIONS") {
    res.statusCode = 204;
    res.setHeader("Access-Control-Allow-Origin", "*");
    res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
    res.setHeader("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
    res.end();
    return;
  }

  if (method === "GET" && pathname === "/api/health") {
    return sendJson(res, 200, {
      ok: true,
      service: "softify-admin",
      storage: FIREBASE_DB_URL ? "firebase" : "tmp",
      ts: new Date().toISOString(),
    });
  }

  const state = await loadState();

  // Client endpoints (no admin credentials)
  if (method === "POST" && pathname === "/api/client/register") {
    try {
      const body = await readBody(req);
      const deviceId = String(body.deviceId || "").trim().slice(0, 128);
      if (!deviceId) return sendJson(res, 400, { error: "deviceId required" });
      const prev = state.devices[deviceId];
      state.devices[deviceId] = {
        deviceId,
        displayName: String(body.displayName || prev?.displayName || "Listener").slice(0, 80),
        appVersion: String(body.appVersion || prev?.appVersion || "5.0.0").slice(0, 32),
        platform: String(body.platform || prev?.platform || "linux").slice(0, 32),
        preferences: body.preferences && typeof body.preferences === "object" ? body.preferences : (prev?.preferences || {}),
        firstSeenAt: prev?.firstSeenAt || new Date().toISOString(),
        lastSeenAt: new Date().toISOString(),
      };
      if (!prev) addLog(state, "device", `Registered: ${state.devices[deviceId].displayName}`);
      await saveState(state);
      return sendJson(res, 200, { ok: true, deviceId });
    } catch (e) {
      return sendJson(res, 400, { error: e.message });
    }
  }

  if (method === "GET" && pathname === "/api/client/state") {
    const deviceId = (url.searchParams.get("deviceId") || "").trim();
    const since = (url.searchParams.get("since") || "").trim();
    if (deviceId && state.devices[deviceId]) {
      state.devices[deviceId].lastSeenAt = new Date().toISOString();
      await saveState(state);
    }
    const sinceMs = since ? Date.parse(since) || 0 : 0;
    const notifications = state.notifications
      .filter((n) => !n.targetDeviceId || n.targetDeviceId === deviceId)
      .filter((n) => !sinceMs || Date.parse(n.createdAt) > sinceMs)
      .slice(0, 25);
    return sendJson(res, 200, {
      config: state.config,
      otaManifest: state.otaManifest,
      notifications,
      serverTime: new Date().toISOString(),
    });
  }

  if (method === "GET" && pathname === "/api/client/ota/manifest") {
    return sendJson(res, 200, state.otaManifest);
  }

  // Admin auth
  if (method === "POST" && pathname === "/api/admin/login") {
    if (!ADMIN_PASSWORD) {
      return sendJson(res, 500, { error: "SOFTIFY_ADMIN_PASSWORD is not configured on Vercel." });
    }
    try {
      const body = await readBody(req);
      if (!safeEqualPassword(body.password)) {
        addLog(state, "auth", "Failed admin login attempt");
        await saveState(state);
        return sendJson(res, 401, { error: "Invalid passcode" });
      }
      addLog(state, "auth", "Admin signed in");
      await saveState(state);
      return sendJson(res, 200, { token: signToken() });
    } catch (e) {
      return sendJson(res, 400, { error: e.message });
    }
  }

  if (method === "POST" && pathname === "/api/admin/logout") {
    return sendJson(res, 200, { ok: true });
  }

  // Protected admin endpoints
  if (pathname.startsWith("/api/admin/")) {
    const auth = req.headers.authorization || "";
    const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
    if (!verifyToken(token)) return sendJson(res, 401, { error: "Unauthorized" });

    if (method === "GET" && pathname === "/api/admin/overview") {
      return sendJson(res, 200, {
        config: state.config,
        otaManifest: state.otaManifest,
        devices: Object.values(state.devices).sort((a, b) => (b.lastSeenAt || "").localeCompare(a.lastSeenAt || "")),
        notifications: state.notifications,
        logs: state.logs,
      });
    }

    if (method === "POST" && pathname === "/api/admin/notifications") {
      try {
        const body = await readBody(req);
        const title = String(body.title || "").trim().slice(0, 120);
        const message = String(body.body || "").trim().slice(0, 500);
        if (!title || !message) return sendJson(res, 400, { error: "Title and message are required" });
        const allowedCats = ["newReleases", "appUpdates", "announcements"];
        const category = allowedCats.includes(body.category) ? body.category : "announcements";
        const notif = {
          id: crypto.randomUUID(),
          title,
          body: message,
          category,
          deepLink: String(body.deepLink || "").trim().slice(0, 160) || null,
          targetDeviceId: String(body.targetDeviceId || "").trim().slice(0, 128) || null,
          createdAt: new Date().toISOString(),
        };
        state.notifications.unshift(notif);
        if (state.notifications.length > 200) state.notifications.length = 200;
        addLog(state, "push", `Sent "${title}" (${notif.targetDeviceId ? `target ${notif.targetDeviceId.slice(0, 8)}` : "broadcast"})`);
        await saveState(state);
        return sendJson(res, 201, { notification: notif });
      } catch (e) {
        return sendJson(res, 400, { error: e.message });
      }
    }

    if (method === "DELETE" && pathname.startsWith("/api/admin/notifications/")) {
      const id = decodeURIComponent(pathname.slice("/api/admin/notifications/".length));
      state.notifications = state.notifications.filter((n) => n.id !== id);
      addLog(state, "push", `Removed notification ${id.slice(0, 8)}`);
      await saveState(state);
      return sendJson(res, 200, { ok: true });
    }

    if (method === "PUT" && pathname === "/api/admin/config") {
      try {
        const body = await readBody(req);
        const next = { ...state.config };
        for (const k of [
          "announcementEnabled",
          "maintenanceMode",
          "liquidGlassDefault",
          "romanizeDefault",
          "spotifyWebLoginEnabled",
          "otaEnabled",
          "autoUpdateCheck",
        ]) {
          if (typeof body[k] === "boolean") next[k] = body[k];
        }
        for (const k of [
          "activeTheme",
          "announcementBanner",
          "maintenanceMessage",
          "defaultQuality",
          "minVersion",
          "latestVersion",
        ]) {
          if (typeof body[k] === "string") next[k] = body[k].slice(0, 300);
        }
        state.config = next;
        addLog(state, "config", `Config updated (theme=${next.activeTheme}, maintenance=${next.maintenanceMode})`);
        await saveState(state);
        return sendJson(res, 200, { config: state.config });
      } catch (e) {
        return sendJson(res, 400, { error: e.message });
      }
    }

    if (method === "PUT" && pathname === "/api/admin/ota") {
      try {
        const body = await readBody(req);
        state.otaManifest = {
          version: String(body.version || state.otaManifest.version).trim().slice(0, 32),
          notes: String(body.notes ?? state.otaManifest.notes).trim().slice(0, 1000),
          url: String(body.url ?? state.otaManifest.url).trim().slice(0, 400),
          sha256: String(body.sha256 ?? state.otaManifest.sha256).trim().slice(0, 128),
          mandatory: typeof body.mandatory === "boolean" ? body.mandatory : state.otaManifest.mandatory,
          publishedAt: new Date().toISOString(),
        };
        addLog(state, "ota", `Published OTA v${state.otaManifest.version}`);
        await saveState(state);
        return sendJson(res, 200, { otaManifest: state.otaManifest });
      } catch (e) {
        return sendJson(res, 400, { error: e.message });
      }
    }

    if (method === "DELETE" && pathname.startsWith("/api/admin/devices/")) {
      const id = decodeURIComponent(pathname.slice("/api/admin/devices/".length));
      delete state.devices[id];
      addLog(state, "device", `Removed device ${id.slice(0, 8)}`);
      await saveState(state);
      return sendJson(res, 200, { ok: true });
    }

    if (method === "DELETE" && pathname === "/api/admin/logs") {
      state.logs = [];
      await saveState(state);
      return sendJson(res, 200, { ok: true });
    }
  }

  return sendJson(res, 404, { error: "Not found" });
}

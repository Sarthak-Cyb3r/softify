import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ENV_PATH = path.join(__dirname, ".env");
const DATA_DIR = path.join(__dirname, "data");
const STATE_PATH = path.join(DATA_DIR, "state.json");
const PUBLIC_INDEX = path.join(__dirname, "public", "index.html");

function loadEnv(filePath) {
  if (!fs.existsSync(filePath)) return;
  const raw = fs.readFileSync(filePath, "utf8");
  for (const line of raw.split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith("#")) continue;
    const eq = trimmed.indexOf("=");
    if (eq === -1) continue;
    const key = trimmed.slice(0, eq).trim();
    const val = trimmed.slice(eq + 1).trim().replace(/^["']|["']$/g, "");
    if (!(key in process.env)) {
      process.env[key] = val;
    }
  }
}

loadEnv(ENV_PATH);

const ADMIN_PASSWORD = process.env.SOFTIFY_ADMIN_PASSWORD || "";
const PORT = Number(process.env.SOFTIFY_ADMIN_PORT || 4310);

if (!ADMIN_PASSWORD) {
  console.error("ERROR: SOFTIFY_ADMIN_PASSWORD is missing. Set it in admin-dashboard/.env");
  process.exit(1);
}

const DEFAULT_STATE = {
  devices: {},
  notifications: [],
  config: {
    activeTheme: "default",
    announcementBanner: "",
    announcementEnabled: false,
    maintenanceMode: false,
    maintenanceMessage: "Softify is currently undergoing brief maintenance.",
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
    notes: "Initial Obsidian cozy release.",
    url: "",
    sha256: "",
    mandatory: false,
    publishedAt: new Date().toISOString(),
  },
  logs: [],
};

function loadState() {
  try {
    if (!fs.existsSync(STATE_PATH)) return structuredClone(DEFAULT_STATE);
    const parsed = JSON.parse(fs.readFileSync(STATE_PATH, "utf8"));
    return {
      devices: parsed.devices && typeof parsed.devices === "object" ? parsed.devices : {},
      notifications: Array.isArray(parsed.notifications) ? parsed.notifications : [],
      config: { ...DEFAULT_STATE.config, ...(parsed.config || {}) },
      otaManifest: { ...DEFAULT_STATE.otaManifest, ...(parsed.otaManifest || {}) },
      logs: Array.isArray(parsed.logs) ? parsed.logs : [],
    };
  } catch {
    return structuredClone(DEFAULT_STATE);
  }
}

const state = loadState();
const sessions = new Map(); // token -> expiresAtMs
const SESSION_TTL_MS = 24 * 60 * 60 * 1000;

function saveState() {
  fs.mkdirSync(DATA_DIR, { recursive: true });
  fs.writeFileSync(STATE_PATH, JSON.stringify(state, null, 2));
}

function addLog(type, message) {
  state.logs.unshift({
    id: crypto.randomUUID(),
    type,
    message,
    at: new Date().toISOString(),
  });
  if (state.logs.length > 150) state.logs.length = 150;
}

function sendJson(res, status, data) {
  res.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Headers": "Content-Type, Authorization",
    "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
  });
  res.end(JSON.stringify(data));
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > 256 * 1024) {
        reject(new Error("Payload too large"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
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

function safeEqualPassword(input) {
  const a = Buffer.from(String(input || ""), "utf8");
  const b = Buffer.from(ADMIN_PASSWORD, "utf8");
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

function requireAuth(req, res) {
  const auth = req.headers.authorization || "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
  const exp = sessions.get(token);
  if (!token || !exp || exp < Date.now()) {
    if (token) sessions.delete(token);
    sendJson(res, 401, { error: "Unauthorized" });
    return null;
  }
  return token;
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
  const pathname = url.pathname;
  const method = req.method || "GET";

  if (method === "OPTIONS") {
    res.writeHead(204, {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Headers": "Content-Type, Authorization",
      "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
    });
    res.end();
    return;
  }

  // Dashboard UI
  if (method === "GET" && (pathname === "/" || pathname === "/index.html")) {
    const html = fs.readFileSync(PUBLIC_INDEX, "utf8");
    res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
    res.end(html);
    return;
  }

  // Health check
  if (method === "GET" && pathname === "/api/health") {
    sendJson(res, 200, { ok: true, service: "softify-admin", ts: new Date().toISOString() });
    return;
  }

  // --- Client API (read/register only, no admin credentials) ---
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
      if (!prev) {
        addLog("device", `New device registered: ${state.devices[deviceId].displayName} (${deviceId.slice(0, 8)})`);
      }
      saveState();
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
    }
    const sinceMs = since ? Date.parse(since) || 0 : 0;
    const notifications = state.notifications
      .filter((n) => !n.targetDeviceId || n.targetDeviceId === deviceId)
      .filter((n) => !sinceMs || Date.parse(n.createdAt) > sinceMs)
      .slice(0, 20);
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

  // --- Admin Auth ---
  if (method === "POST" && pathname === "/api/admin/login") {
    try {
      const body = await readBody(req);
      if (!safeEqualPassword(body.password)) {
        addLog("auth", "Failed admin login attempt");
        saveState();
        return sendJson(res, 401, { error: "Invalid password" });
      }
      const token = crypto.randomBytes(32).toString("hex");
      sessions.set(token, Date.now() + SESSION_TTL_MS);
      addLog("auth", "Admin signed in");
      saveState();
      return sendJson(res, 200, { token });
    } catch (e) {
      return sendJson(res, 400, { error: e.message });
    }
  }

  if (method === "POST" && pathname === "/api/admin/logout") {
    const token = requireAuth(req, res);
    if (!token) return;
    sessions.delete(token);
    return sendJson(res, 200, { ok: true });
  }

  // --- Protected Admin Routes ---
  if (pathname.startsWith("/api/admin/")) {
    const token = requireAuth(req, res);
    if (!token) return;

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
        if (!title || !message) {
          return sendJson(res, 400, { error: "Title and message are required" });
        }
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
        addLog("push", `Sent "${title}" (${notif.targetDeviceId ? `device ${notif.targetDeviceId.slice(0, 8)}` : "broadcast"})`);
        saveState();
        return sendJson(res, 201, { notification: notif });
      } catch (e) {
        return sendJson(res, 400, { error: e.message });
      }
    }

    if (method === "DELETE" && pathname.startsWith("/api/admin/notifications/")) {
      const id = decodeURIComponent(pathname.slice("/api/admin/notifications/".length));
      state.notifications = state.notifications.filter((n) => n.id !== id);
      addLog("push", `Removed notification ${id.slice(0, 8)}`);
      saveState();
      return sendJson(res, 200, { ok: true });
    }

    if (method === "PUT" && pathname === "/api/admin/config") {
      try {
        const body = await readBody(req);
        const next = { ...state.config };
        const boolKeys = [
          "announcementEnabled",
          "maintenanceMode",
          "liquidGlassDefault",
          "romanizeDefault",
          "spotifyWebLoginEnabled",
          "otaEnabled",
          "autoUpdateCheck",
        ];
        for (const k of boolKeys) {
          if (typeof body[k] === "boolean") next[k] = body[k];
        }
        const strKeys = [
          "activeTheme",
          "announcementBanner",
          "maintenanceMessage",
          "defaultQuality",
          "minVersion",
          "latestVersion",
        ];
        for (const k of strKeys) {
          if (typeof body[k] === "string") next[k] = body[k].slice(0, 300);
        }
        state.config = next;
        addLog("config", `Updated remote config (theme=${next.activeTheme}, maintenance=${next.maintenanceMode})`);
        saveState();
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
        addLog("ota", `Published OTA manifest v${state.otaManifest.version}`);
        saveState();
        return sendJson(res, 200, { otaManifest: state.otaManifest });
      } catch (e) {
        return sendJson(res, 400, { error: e.message });
      }
    }

    if (method === "DELETE" && pathname.startsWith("/api/admin/devices/")) {
      const id = decodeURIComponent(pathname.slice("/api/admin/devices/".length));
      delete state.devices[id];
      addLog("device", `Removed device ${id.slice(0, 8)}`);
      saveState();
      return sendJson(res, 200, { ok: true });
    }

    if (method === "DELETE" && pathname === "/api/admin/logs") {
      state.logs = [];
      saveState();
      return sendJson(res, 200, { ok: true });
    }
  }

  sendJson(res, 404, { error: "Not found" });
});

server.listen(PORT, "127.0.0.1", () => {
  console.log(`Softify Admin Dashboard running at http://127.0.0.1:${PORT}`);
});

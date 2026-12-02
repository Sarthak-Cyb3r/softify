//! Axum backend implementation for Softify Fleet Command Center, backed by `resolver_rs`.

use std::collections::{HashMap, HashSet};
use std::fs;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};

use axum::body::to_bytes;
use axum::extract::Request;
use axum::http::{HeaderValue, Method, StatusCode, header};
use axum::response::Response;
use serde_json::{Map, Value, json};

#[derive(Clone)]
struct Store {
    inner: Arc<Mutex<StoreInner>>,
}

struct StoreInner {
    data_dir: PathBuf,
    public_dir: PathBuf,
    devices: indexmap_vec::DeviceMap,
    targeted_notices: Map<String, Value>,
    audit_logs: Vec<Value>,
    config: Map<String, Value>,
    deleted_device_ids: HashSet<String>,
}

/// Preserves insertion order like JS `Map` while supporting fast lookup by ID.
mod indexmap_vec {
    use serde_json::Value;

    #[derive(Default)]
    pub struct DeviceMap {
        entries: Vec<(String, Value)>,
    }

    impl DeviceMap {
        pub fn get(&self, id: &str) -> Option<&Value> {
            self.entries.iter().find(|(k, _)| k == id).map(|(_, v)| v)
        }

        pub fn get_mut(&mut self, id: &str) -> Option<&mut Value> {
            self.entries
                .iter_mut()
                .find(|(k, _)| k == id)
                .map(|(_, v)| v)
        }

        pub fn insert(&mut self, id: String, val: Value) {
            if let Some((_, existing)) = self.entries.iter_mut().find(|(k, _)| k == &id) {
                *existing = val;
            } else {
                self.entries.push((id, val));
            }
        }

        pub fn remove(&mut self, id: &str) -> Option<Value> {
            let pos = self.entries.iter().position(|(k, _)| k == id)?;
            Some(self.entries.remove(pos).1)
        }

        pub fn len(&self) -> usize {
            self.entries.len()
        }

        pub fn keys(&self) -> Vec<String> {
            self.entries.iter().map(|(k, _)| k.clone()).collect()
        }

        pub fn values(&self) -> Vec<&Value> {
            self.entries.iter().map(|(_, v)| v).collect()
        }
    }
}

fn now_millis() -> u128 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis())
        .unwrap_or(0)
}

fn format_iso_from_millis(ms: u128) -> String {
    let secs = (ms / 1000) as i64;
    let millis = (ms % 1000) as u32;
    let days = secs.div_euclid(86_400);
    let rem = secs.rem_euclid(86_400);
    let hour = rem / 3600;
    let min = (rem % 3600) / 60;
    let sec = rem % 60;

    // Howard Hinnant civil_from_days
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = mp + if mp < 10 { 3 } else { -9 };
    let year = y + if m <= 2 { 1 } else { 0 };

    format!("{year:04}-{m:02}-{d:02}T{hour:02}:{min:02}:{sec:02}.{millis:03}Z")
}

fn parse_iso_millis(s: &str) -> i128 {
    // Expects YYYY-MM-DDTHH:MM:SS(.mmm)Z
    let bytes = s.as_bytes();
    if bytes.len() < 19 || bytes.get(4) != Some(&b'-') || bytes.get(7) != Some(&b'-') {
        return 0;
    }
    let parse = |range: std::ops::Range<usize>| -> Option<i64> {
        std::str::from_utf8(bytes.get(range)?).ok()?.parse().ok()
    };
    let (Some(y), Some(m), Some(d), Some(hh), Some(mm), Some(ss)) = (
        parse(0..4),
        parse(5..7),
        parse(8..10),
        parse(11..13),
        parse(14..16),
        parse(17..19),
    ) else {
        return 0;
    };
    let mut ms = 0i128;
    if bytes.get(19) == Some(&b'.') {
        let end = bytes[20..]
            .iter()
            .position(|b| !b.is_ascii_digit())
            .map(|p| 20 + p)
            .unwrap_or(bytes.len());
        if let Ok(frac) = std::str::from_utf8(&bytes[20..end])
            .unwrap_or("")
            .parse::<i128>()
        {
            ms = frac;
        }
    }
    let y_adj = y - if m <= 2 { 1 } else { 0 };
    let era = if y_adj >= 0 { y_adj } else { y_adj - 399 } / 400;
    let yoe = y_adj - era * 400;
    let doy = (153 * (m + if m > 2 { -3 } else { 9 }) + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    let days = era * 146_097 + doe - 719_468;
    let secs = (days as i128) * 86_400 + (hh as i128) * 3600 + (mm as i128) * 60 + (ss as i128);
    secs * 1000 + ms
}

fn default_config() -> Map<String, Value> {
    let admin_key = std::env::var("ADMIN_KEY").unwrap_or_else(|_| "2010".to_string());
    let mut cfg = Map::new();
    cfg.insert("adminKey".into(), Value::String(admin_key));
    cfg.insert("defaultPolicy".into(), Value::String("auto_allow".into()));
    cfg.insert("broadcastBanner".into(), Value::String(String::new()));
    cfg.insert("broadcastNotice".into(), Value::Null);
    cfg.insert("maintenanceMode".into(), Value::Bool(false));
    cfg.insert(
        "maintenanceMessage".into(),
        Value::String(
            "Softify is currently undergoing brief maintenance. Normal playback will resume shortly."
                .into(),
        ),
    );
    cfg.insert("minAppVersion".into(), Value::String("3.0.6".into()));
    cfg.insert(
        "features".into(),
        json!({
            "spotifyLyrics": true,
            "pipedFallback": true,
            "discordRpc": true,
            "autoHeartbeat": true,
            "losslessStream": false,
            "canvasVideo": true
        }),
    );
    cfg.insert("heartbeatIntervalSeconds".into(), json!(60));
    cfg.insert(
        "serverName".into(),
        Value::String("Softify Fleet Command Center".into()),
    );
    cfg
}

fn resolve_base_dirs() -> (PathBuf, PathBuf) {
    let cwd = std::env::current_dir().unwrap_or_else(|_| PathBuf::from("."));
    (cwd.join("data"), cwd.join("public"))
}

impl Store {
    fn new() -> Self {
        let (data_dir, public_dir) = resolve_base_dirs();
        let _ = fs::create_dir_all(&data_dir);
        let mut config = default_config();
        if let Ok(raw) = fs::read_to_string(data_dir.join("config.json"))
            && let Ok(Value::Object(parsed)) = serde_json::from_str::<Value>(&raw)
        {
            for (k, v) in parsed {
                config.insert(k, v);
            }
        }
        let mut devices = indexmap_vec::DeviceMap::default();
        if let Ok(raw) = fs::read_to_string(data_dir.join("devices.json"))
            && let Ok(parsed) = serde_json::from_str::<Value>(&raw)
        {
            let items: Vec<Value> = match parsed {
                Value::Array(arr) => arr,
                Value::Object(map) => map.into_values().collect(),
                _ => Vec::new(),
            };
            for item in items {
                if let Some(id) = item.get("id").and_then(Value::as_str) {
                    devices.insert(id.to_string(), item);
                }
            }
        }
        Self {
            inner: Arc::new(Mutex::new(StoreInner {
                data_dir,
                public_dir,
                devices,
                targeted_notices: Map::new(),
                audit_logs: Vec::new(),
                config,
                deleted_device_ids: HashSet::new(),
            })),
        }
    }
}

impl StoreInner {
    fn save_local_backup(&self) {
        let dev_list: Vec<&Value> = self.devices.values();
        if let Ok(text) = serde_json::to_string_pretty(&dev_list) {
            let _ = fs::write(self.data_dir.join("devices.json"), text);
        }
        if let Ok(text) = serde_json::to_string_pretty(&self.config) {
            let _ = fs::write(self.data_dir.join("config.json"), text);
        }
    }

    fn log_event(&mut self, event: &str, target: &str, details: &str, level: &str) {
        let ms = now_millis();
        let entry = json!({
            "id": format!("{ms}-rust"),
            "timestamp": format_iso_from_millis(ms),
            "event": event,
            "target": if target.is_empty() { "system" } else { target },
            "details": details,
            "level": level,
        });
        self.audit_logs.insert(0, entry);
        if self.audit_logs.len() > 100 {
            self.audit_logs.pop();
        }
    }

    fn sync_device(&mut self, info: &Map<String, Value>, client_ip: &str) -> Value {
        let id = info
            .get("deviceId")
            .and_then(Value::as_str)
            .unwrap_or("")
            .trim()
            .to_string();
        let now = format_iso_from_millis(now_millis());

        let resolved =
            resolver_rs::port::resolve_exact_device_model(Value::Object(info.clone()))
                .unwrap_or_else(|_| json!({"commercialName": "Mobile Device", "modelCode": "Mobile Device", "brand": "Unknown"}));
        let commercial_model = resolved
            .get("commercialName")
            .and_then(Value::as_str)
            .unwrap_or("")
            .to_string();
        let model_code = str_field(info, "modelCode").unwrap_or_else(|| {
            resolved
                .get("modelCode")
                .and_then(Value::as_str)
                .unwrap_or("")
                .to_string()
        });
        let brand = str_field(info, "brand").unwrap_or_else(|| {
            resolved
                .get("brand")
                .and_then(Value::as_str)
                .unwrap_or("")
                .to_string()
        });

        let is_physical = match info.get("isPhysicalDevice") {
            Some(Value::Bool(b)) => *b,
            Some(Value::String(s)) => s != "false",
            _ => true,
        };

        if let Some(existing) = self.devices.get_mut(&id) {
            if let Some(map) = existing.as_object_mut() {
                map.insert("lastSeen".into(), Value::String(now));
                let pings = map.get("pingCount").and_then(Value::as_i64).unwrap_or(0) + 1;
                map.insert("pingCount".into(), json!(pings));
                if !client_ip.is_empty() {
                    map.insert("ipAddress".into(), Value::String(client_ip.to_string()));
                }
                for key in [
                    "platform",
                    "osVersion",
                    "manufacturer",
                    "hardware",
                    "board",
                    "fingerprint",
                    "appVersion",
                ] {
                    if let Some(v) = str_field(info, key) {
                        map.insert(key.into(), Value::String(v));
                    }
                }
                if !commercial_model.is_empty() {
                    map.insert("deviceModel".into(), Value::String(commercial_model));
                }
                if !model_code.is_empty() {
                    map.insert("modelCode".into(), Value::String(model_code));
                }
                if !brand.is_empty() {
                    map.insert("brand".into(), Value::String(brand));
                }
                if info.contains_key("isPhysicalDevice") {
                    map.insert("isPhysicalDevice".into(), Value::Bool(is_physical));
                }
                if let Some(alias) = str_field(info, "customAlias") {
                    let cur = map.get("customAlias").and_then(Value::as_str).unwrap_or("");
                    if cur.is_empty() {
                        map.insert("customAlias".into(), Value::String(alias));
                    }
                }
                if !map.contains_key("maintenanceAffected") {
                    map.insert("maintenanceAffected".into(), Value::Bool(true));
                }
                if !map.contains_key("pendingCommands") {
                    map.insert("pendingCommands".into(), Value::Array(Vec::new()));
                }
            }
            return self.devices.get(&id).cloned().unwrap_or(Value::Null);
        }

        let initial_status = if self.config.get("defaultPolicy").and_then(Value::as_str)
            == Some("require_approval")
        {
            "pending"
        } else {
            "allowed"
        };
        let block_reason = if initial_status == "pending" {
            "Device pending administrator approval"
        } else {
            ""
        };

        let mut dev = Map::new();
        dev.insert("id".into(), Value::String(id.clone()));
        dev.insert(
            "customAlias".into(),
            Value::String(str_field(info, "customAlias").unwrap_or_default()),
        );
        dev.insert(
            "platform".into(),
            Value::String(str_field(info, "platform").unwrap_or_else(|| "unknown".into())),
        );
        dev.insert(
            "osVersion".into(),
            Value::String(str_field(info, "osVersion").unwrap_or_default()),
        );
        dev.insert(
            "deviceModel".into(),
            Value::String(commercial_model.clone()),
        );
        dev.insert("modelCode".into(), Value::String(model_code));
        dev.insert("brand".into(), Value::String(brand.clone()));
        dev.insert(
            "manufacturer".into(),
            Value::String(str_field(info, "manufacturer").unwrap_or_else(|| brand.clone())),
        );
        dev.insert(
            "hardware".into(),
            Value::String(str_field(info, "hardware").unwrap_or_default()),
        );
        dev.insert(
            "board".into(),
            Value::String(str_field(info, "board").unwrap_or_default()),
        );
        dev.insert("isPhysicalDevice".into(), Value::Bool(is_physical));
        dev.insert(
            "fingerprint".into(),
            Value::String(str_field(info, "fingerprint").unwrap_or_default()),
        );
        dev.insert(
            "appVersion".into(),
            Value::String(str_field(info, "appVersion").unwrap_or_else(|| "3.0.6".into())),
        );
        dev.insert("ipAddress".into(), Value::String(client_ip.to_string()));
        dev.insert("status".into(), Value::String(initial_status.into()));
        dev.insert("blockReason".into(), Value::String(block_reason.into()));
        dev.insert("maintenanceAffected".into(), Value::Bool(true));
        dev.insert("pendingCommands".into(), Value::Array(Vec::new()));
        dev.insert("firstSeen".into(), Value::String(now.clone()));
        dev.insert("lastSeen".into(), Value::String(now));
        dev.insert("pingCount".into(), json!(1));
        let dev_val = Value::Object(dev);
        self.devices.insert(id.clone(), dev_val.clone());
        let short_id: String = id.chars().take(8).collect();
        self.log_event(
            "DEVICE_REGISTERED",
            &commercial_model,
            &format!("New {brand} device registered ({short_id}) from IP {client_ip}"),
            "success",
        );
        dev_val
    }

    fn get_all_devices(&self) -> Vec<Value> {
        let now = now_millis() as i128;
        let five_min = now - 5 * 60 * 1000;
        let one_day = now - 24 * 60 * 60 * 1000;
        let mut out: Vec<(i128, Value)> = self
            .devices
            .values()
            .into_iter()
            .map(|d| {
                let mut map = d.as_object().cloned().unwrap_or_default();
                let resolved =
                    resolver_rs::port::resolve_exact_device_model(d.clone()).unwrap_or(Value::Null);
                let model = resolved
                    .get("commercialName")
                    .and_then(Value::as_str)
                    .filter(|s| !s.is_empty())
                    .or_else(|| map.get("deviceModel").and_then(Value::as_str))
                    .unwrap_or("Mobile Device")
                    .to_string();
                let model_code = str_field(&map, "modelCode").unwrap_or_else(|| {
                    resolved
                        .get("modelCode")
                        .and_then(Value::as_str)
                        .unwrap_or("")
                        .to_string()
                });
                let brand = str_field(&map, "brand").unwrap_or_else(|| {
                    resolved
                        .get("brand")
                        .and_then(Value::as_str)
                        .unwrap_or("")
                        .to_string()
                });
                let last_str = map.get("lastSeen").and_then(Value::as_str).unwrap_or("");
                let last = parse_iso_millis(last_str);
                let is_online = last >= five_min;
                let is_active_today = !is_online && last >= one_day;
                let is_offline = last < one_day;
                let maint_affected =
                    map.get("maintenanceAffected").and_then(Value::as_bool) != Some(false);
                map.insert("deviceModel".into(), Value::String(model));
                map.insert("modelCode".into(), Value::String(model_code));
                map.insert("brand".into(), Value::String(brand));
                map.insert("maintenanceAffected".into(), Value::Bool(maint_affected));
                map.insert("isOnline".into(), Value::Bool(is_online));
                map.insert("isActiveToday".into(), Value::Bool(is_active_today));
                map.insert("isOffline".into(), Value::Bool(is_offline));
                (last, Value::Object(map))
            })
            .collect();
        out.sort_by_key(|a| std::cmp::Reverse(a.0));
        out.into_iter().map(|(_, v)| v).collect()
    }

    fn update_device(&mut self, id: &str, updates: &Map<String, Value>) -> Option<Value> {
        let existing = self.devices.get(id)?.as_object()?.clone();
        let mut map = existing;
        let model_name = map
            .get("deviceModel")
            .and_then(Value::as_str)
            .unwrap_or("")
            .to_string();
        let short_id: String = map
            .get("id")
            .and_then(Value::as_str)
            .unwrap_or("")
            .chars()
            .take(8)
            .collect();

        let mut logs_to_add: Vec<(&'static str, String, String, &'static str)> = Vec::new();
        if let Some(status_val) = updates.get("status").filter(|v| !v.is_null())
            && let Some(status) = status_val.as_str()
        {
            map.insert("status".into(), Value::String(status.to_string()));
            if status == "allowed" {
                map.insert("blockReason".into(), Value::String(String::new()));
                logs_to_add.push((
                    "DEVICE_ALLOWED",
                    model_name.clone(),
                    "Device unblocked by administrator".into(),
                    "success",
                ));
            } else if status == "blocked" {
                let r = updates
                    .get("blockReason")
                    .and_then(Value::as_str)
                    .filter(|s| !s.is_empty())
                    .unwrap_or("Manual block");
                logs_to_add.push((
                    "DEVICE_BLOCKED",
                    model_name.clone(),
                    format!("Device suspended: {r}"),
                    "warning",
                ));
            }
        }
        if let Some(ma) = updates.get("maintenanceAffected").filter(|v| !v.is_null()) {
            let b = ma.as_bool().unwrap_or(false);
            map.insert("maintenanceAffected".into(), Value::Bool(b));
            let verb = if b {
                "marked as affected by"
            } else {
                "exempted from"
            };
            logs_to_add.push((
                "MAINTENANCE_TARGET",
                model_name.clone(),
                format!("Device {short_id} {verb} maintenance mode"),
                "info",
            ));
        }
        if let Some(br) = updates.get("blockReason").filter(|v| !v.is_null()) {
            map.insert("blockReason".into(), br.clone());
        }
        if let Some(alias) = updates.get("customAlias").filter(|v| !v.is_null()) {
            let alias_str = alias.as_str().unwrap_or("");
            map.insert("customAlias".into(), alias.clone());
            logs_to_add.push((
                "ALIAS_UPDATED",
                model_name,
                format!("Alias renamed to '{alias_str}'"),
                "info",
            ));
        }
        for key in ["ipAddress", "lastSeen", "pingCount"] {
            if let Some(v) = updates.get(key).filter(|v| !v.is_null()) {
                map.insert(key.into(), v.clone());
            }
        }
        let updated = Value::Object(map);
        self.devices.insert(id.to_string(), updated.clone());
        for (ev, tgt, det, lvl) in logs_to_add {
            self.log_event(ev, &tgt, &det, lvl);
        }
        Some(updated)
    }

    fn get_stats(&self) -> Value {
        let now = now_millis() as i128;
        let one_day = now - 24 * 60 * 60 * 1000;
        let five_min = now - 5 * 60 * 1000;

        let mut online_now = 0usize;
        let mut active_today = 0usize;
        let mut offline_count = 0usize;
        let mut allowed_count = 0usize;
        let mut blocked_count = 0usize;
        let mut pending_count = 0usize;
        let mut maint_affected = 0usize;
        let mut maint_exempt = 0usize;
        let mut platforms = Map::new();
        let mut versions = Map::new();

        for d in self.devices.values() {
            let last = d
                .get("lastSeen")
                .and_then(Value::as_str)
                .map(parse_iso_millis)
                .unwrap_or(0);
            if last >= five_min {
                online_now += 1;
            } else if last >= one_day {
                active_today += 1;
            } else {
                offline_count += 1;
            }

            match d.get("status").and_then(Value::as_str) {
                Some("allowed") => allowed_count += 1,
                Some("blocked") => blocked_count += 1,
                Some("pending") => pending_count += 1,
                _ => {}
            }

            if d.get("maintenanceAffected").and_then(Value::as_bool) == Some(false) {
                maint_exempt += 1;
            } else {
                maint_affected += 1;
            }

            let p = d
                .get("platform")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
                .unwrap_or("other")
                .to_lowercase();
            let cur_p = platforms.get(&p).and_then(Value::as_u64).unwrap_or(0) + 1;
            platforms.insert(p, json!(cur_p));

            let v = d
                .get("appVersion")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
                .unwrap_or("legacy")
                .to_string();
            let cur_v = versions.get(&v).and_then(Value::as_u64).unwrap_or(0) + 1;
            versions.insert(v, json!(cur_v));
        }

        let maint_mode = self
            .config
            .get("maintenanceMode")
            .and_then(Value::as_bool)
            .unwrap_or(false);
        let min_ver = self
            .config
            .get("minAppVersion")
            .and_then(Value::as_str)
            .filter(|s| !s.is_empty())
            .unwrap_or("3.0.6");
        let broadcast_active = self
            .config
            .get("broadcastNotice")
            .is_some_and(|v| !v.is_null())
            || self
                .config
                .get("broadcastBanner")
                .and_then(Value::as_str)
                .is_some_and(|s| !s.is_empty());

        json!({
            "total": self.devices.len(),
            "onlineNow": online_now,
            "activeToday": active_today,
            "offlineCount": offline_count,
            "allowedCount": allowed_count,
            "blockedCount": blocked_count,
            "pendingCount": pending_count,
            "maintenanceAffectedCount": maint_affected,
            "maintenanceExemptCount": maint_exempt,
            "platforms": platforms,
            "versions": versions,
            "maintenanceMode": maint_mode,
            "minAppVersion": min_ver,
            "broadcastActive": broadcast_active,
        })
    }
}

fn str_field(map: &Map<String, Value>, key: &str) -> Option<String> {
    map.get(key)
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
}

fn store() -> &'static Store {
    static STORE: OnceLock<Store> = OnceLock::new();
    STORE.get_or_init(Store::new)
}

fn json_response(status: StatusCode, body: &Value) -> Response {
    let text = serde_json::to_string(body).unwrap_or_else(|_| "{}".into());
    Response::builder()
        .status(status)
        .header(header::ACCESS_CONTROL_ALLOW_ORIGIN, "*")
        .header(header::CONTENT_TYPE, "application/json; charset=utf-8")
        .header(header::ETAG, "\"1\"")
        .body(axum::body::Body::from(text))
        .unwrap()
}

fn express_404(method: &Method, path: &str) -> Response {
    let escaped = path
        .replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;");
    let html = format!(
        "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n<title>Error</title>\n</head>\n<body>\n<pre>Cannot {method} {escaped}</pre>\n</body>\n</html>\n"
    );
    Response::builder()
        .status(StatusCode::NOT_FOUND)
        .header(header::ACCESS_CONTROL_ALLOW_ORIGIN, "*")
        .header("content-security-policy", "default-src 'none'")
        .header(header::CONTENT_TYPE, "text/html; charset=utf-8")
        .header("x-content-type-options", "nosniff")
        .body(axum::body::Body::from(html))
        .unwrap()
}

fn query_param(query: &str, key: &str) -> Option<String> {
    for pair in query.split('&') {
        if let Some((k, v)) = pair.split_once('=')
            && k == key
        {
            return Some(percent_decode(v));
        }
    }
    None
}

fn percent_decode(s: &str) -> String {
    let bytes = s.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%'
            && i + 2 < bytes.len()
            && let Ok(hex) = std::str::from_utf8(&bytes[i + 1..i + 3])
            && let Ok(val) = u8::from_str_radix(hex, 16)
        {
            out.push(val);
            i += 3;
            continue;
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn check_admin(req: &Request, expected_key: &str) -> bool {
    let auth = req
        .headers()
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    let query = req.uri().query().unwrap_or("");
    let token = if let Some(rest) = auth.strip_prefix("Bearer ") {
        Some(rest.to_string())
    } else {
        query_param(query, "key").or_else(|| {
            req.headers()
                .get("x-admin-key")
                .and_then(|v| v.to_str().ok())
                .map(str::to_string)
        })
    };
    let Some(tok) = token else {
        return false;
    };
    if tok.is_empty() || tok.len() != expected_key.len() {
        return false;
    }
    let mut diff = 0u8;
    for (a, b) in tok.bytes().zip(expected_key.bytes()) {
        diff |= a ^ b;
    }
    diff == 0
}

fn client_ip(req: &Request) -> String {
    if let Some(fwd) = req
        .headers()
        .get("x-forwarded-for")
        .and_then(|v| v.to_str().ok())
        && let Some(first) = fwd.split(',').next()
    {
        return first.trim().to_string();
    }
    "127.0.0.1".to_string()
}

fn csv_escape(s: &str) -> String {
    s.replace('"', "\"\"")
}

/// `route` is the route as wired (`GET /users/{id}`, or `*`), `params` its path parameters.
pub async fn handle(_route: &str, _params: HashMap<String, String>, req: Request) -> Response {
    let method = req.method().clone();
    let raw_path = req.uri().path().to_string();
    let decoded_path = percent_decode(&raw_path);
    let query = req.uri().query().unwrap_or("").to_string();
    let ip = client_ip(&req);

    // Pre-check admin auth using current config key before consuming body
    let admin_ok = {
        let guard = store().inner.lock().unwrap();
        let expected = guard
            .config
            .get("adminKey")
            .and_then(Value::as_str)
            .unwrap_or("");
        check_admin(&req, expected)
    };

    if method == Method::OPTIONS {
        return Response::builder()
            .status(StatusCode::NO_CONTENT)
            .header(header::ACCESS_CONTROL_ALLOW_ORIGIN, "*")
            .header(
                header::ACCESS_CONTROL_ALLOW_METHODS,
                "GET,HEAD,PUT,PATCH,POST,DELETE",
            )
            .body(axum::body::Body::empty())
            .unwrap();
    }

    let body_bytes = to_bytes(req.into_body(), 4 * 1024 * 1024)
        .await
        .unwrap_or_default();
    let body_json: Map<String, Value> = serde_json::from_slice::<Value>(&body_bytes)
        .ok()
        .and_then(|v| v.as_object().cloned())
        .unwrap_or_default();

    let mut guard = store().inner.lock().unwrap();

    // 1. Health
    if method == Method::GET && decoded_path == "/health" {
        return json_response(
            StatusCode::OK,
            &json!({
                "status": "ok",
                "devicesCount": guard.devices.len(),
                "time": format_iso_from_millis(now_millis()),
            }),
        );
    }

    // 2. Device Sync
    if method == Method::POST && decoded_path == "/api/device/sync" {
        let dev_id = body_json
            .get("deviceId")
            .and_then(Value::as_str)
            .map(str::trim)
            .unwrap_or("");
        if dev_id.is_empty() {
            return json_response(
                StatusCode::BAD_REQUEST,
                &json!({"error": "Missing deviceId parameter"}),
            );
        }
        let mut device = guard.sync_device(&body_json, &ip);
        let commands = device
            .get("pendingCommands")
            .cloned()
            .unwrap_or_else(|| Value::Array(Vec::new()));
        if let Some(obj) = device.as_object_mut() {
            obj.insert("pendingCommands".into(), Value::Array(Vec::new()));
        }
        guard.devices.insert(dev_id.to_string(), device.clone());
        guard.save_local_backup();

        let status_str = device
            .get("status")
            .and_then(Value::as_str)
            .unwrap_or("allowed");
        let mut is_allowed = status_str == "allowed";
        let mut block_reason = device
            .get("blockReason")
            .and_then(Value::as_str)
            .filter(|s| !s.is_empty())
            .unwrap_or("Access restricted by administrator")
            .to_string();
        let is_maint_affected =
            device.get("maintenanceAffected").and_then(Value::as_bool) != Some(false);
        let maint_mode = guard
            .config
            .get("maintenanceMode")
            .and_then(Value::as_bool)
            .unwrap_or(false);
        let in_maint = maint_mode && is_maint_affected;
        if in_maint {
            is_allowed = false;
            block_reason = guard
                .config
                .get("maintenanceMessage")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
                .unwrap_or("Softify is currently undergoing maintenance.")
                .to_string();
        }

        let banner = guard
            .config
            .get("broadcastBanner")
            .and_then(Value::as_str)
            .filter(|s| !s.is_empty())
            .map(|s| Value::String(s.to_string()))
            .unwrap_or(Value::Null);
        let mut notice = guard
            .targeted_notices
            .get(dev_id)
            .cloned()
            .unwrap_or(Value::Null);
        if notice.is_null() {
            if let Some(bn) = guard.config.get("broadcastNotice").filter(|v| !v.is_null()) {
                notice = bn.clone();
            } else if let Value::String(ref b) = banner {
                notice = json!({
                    "id": "active-banner",
                    "title": "Announcement",
                    "message": b,
                    "type": "info"
                });
            }
        }
        let min_ver = guard
            .config
            .get("minAppVersion")
            .and_then(Value::as_str)
            .unwrap_or("");
        let app_ver = body_json
            .get("appVersion")
            .and_then(Value::as_str)
            .unwrap_or("");
        if !min_ver.is_empty() && !app_ver.is_empty() && app_ver != min_ver && notice.is_null() {
            notice = json!({
                "id": format!("update-req-{min_ver}"),
                "title": "Softify Update Available",
                "message": format!("Softify v{min_ver} is now available with the latest features. Please update your app."),
                "type": "warning"
            });
        }

        let out_status = if is_allowed {
            "allowed"
        } else if in_maint {
            "maintenance"
        } else {
            status_str
        };
        let mut resp = Map::new();
        resp.insert("success".into(), Value::Bool(true));
        resp.insert("allowed".into(), Value::Bool(is_allowed));
        resp.insert("status".into(), Value::String(out_status.into()));
        if !is_allowed {
            resp.insert("reason".into(), Value::String(block_reason));
        }
        resp.insert("maintenanceExempt".into(), Value::Bool(!is_maint_affected));
        resp.insert("banner".into(), banner);
        resp.insert("notice".into(), notice);
        resp.insert("commands".into(), commands);
        resp.insert(
            "config".into(),
            json!({
                "features": guard.config.get("features").cloned().unwrap_or(Value::Null),
                "heartbeatIntervalSeconds": guard.config.get("heartbeatIntervalSeconds").and_then(Value::as_i64).unwrap_or(60),
                "minAppVersion": if min_ver.is_empty() { "3.0.6" } else { min_ver },
                "maintenanceMode": maint_mode,
                "maintenanceExempt": !is_maint_affected,
            }),
        );
        resp.insert(
            "serverTime".into(),
            Value::String(format_iso_from_millis(now_millis())),
        );
        return json_response(StatusCode::OK, &Value::Object(resp));
    }

    // 3. Device Status
    if method == Method::GET
        && let Some(id) = decoded_path.strip_prefix("/api/device/status/")
        && !id.is_empty()
        && !id.contains('/')
    {
        let Some(device) = guard.devices.get(id) else {
            return json_response(StatusCode::NOT_FOUND, &json!({"error": "Device not found"}));
        };
        let is_maint_affected =
            device.get("maintenanceAffected").and_then(Value::as_bool) != Some(false);
        let maint_mode = guard
            .config
            .get("maintenanceMode")
            .and_then(Value::as_bool)
            .unwrap_or(false);
        let in_maint = maint_mode && is_maint_affected;
        let status_str = device
            .get("status")
            .and_then(Value::as_str)
            .unwrap_or("allowed");
        let mut is_allowed = status_str == "allowed";
        let mut reason = device
            .get("blockReason")
            .and_then(Value::as_str)
            .filter(|s| !s.is_empty())
            .unwrap_or("Access restricted by administrator")
            .to_string();
        if in_maint {
            is_allowed = false;
            reason = guard
                .config
                .get("maintenanceMessage")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
                .unwrap_or("Softify is currently undergoing maintenance.")
                .to_string();
        }
        let out_status = if is_allowed {
            "allowed"
        } else if in_maint {
            "maintenance"
        } else {
            status_str
        };
        let banner = guard
            .config
            .get("broadcastBanner")
            .and_then(Value::as_str)
            .filter(|s| !s.is_empty())
            .map(|s| Value::String(s.to_string()))
            .unwrap_or(Value::Null);
        let mut resp = Map::new();
        resp.insert("allowed".into(), Value::Bool(is_allowed));
        resp.insert("status".into(), Value::String(out_status.into()));
        if !is_allowed {
            resp.insert("reason".into(), Value::String(reason));
        }
        resp.insert("maintenanceExempt".into(), Value::Bool(!is_maint_affected));
        resp.insert("banner".into(), banner);
        return json_response(StatusCode::OK, &Value::Object(resp));
    }

    // 4. Admin Login
    if method == Method::POST && decoded_path == "/api/admin/login" {
        let pass = body_json
            .get("key")
            .or_else(|| body_json.get("password"))
            .and_then(Value::as_str)
            .unwrap_or("")
            .trim()
            .to_string();
        let expected = guard
            .config
            .get("adminKey")
            .and_then(Value::as_str)
            .unwrap_or("")
            .to_string();
        if pass == expected {
            guard.log_event(
                "ADMIN_LOGIN",
                "Dashboard",
                "Admin logged in successfully",
                "info",
            );
            return json_response(StatusCode::OK, &json!({"success": true, "token": expected}));
        }
        return json_response(
            StatusCode::UNAUTHORIZED,
            &json!({"success": false, "error": "Incorrect Admin Password"}),
        );
    }

    // Admin routes check
    let unauthorized = || {
        json_response(
            StatusCode::UNAUTHORIZED,
            &json!({"error": "Unauthorized: Invalid or missing Admin Key"}),
        )
    };

    if method == Method::GET && decoded_path == "/api/admin/stats" {
        if !admin_ok {
            return unauthorized();
        }
        return json_response(
            StatusCode::OK,
            &json!({"success": true, "stats": guard.get_stats()}),
        );
    }

    if method == Method::GET && decoded_path == "/api/admin/devices" {
        if !admin_ok {
            return unauthorized();
        }
        return json_response(
            StatusCode::OK,
            &json!({"success": true, "devices": guard.get_all_devices()}),
        );
    }

    if method == Method::POST && decoded_path == "/api/admin/devices/maintenance-batch" {
        if !admin_ok {
            return unauthorized();
        }
        let is_affected = body_json
            .get("affected")
            .and_then(Value::as_bool)
            .unwrap_or(false);
        let targets: Vec<String> = if body_json.get("all").and_then(Value::as_bool) == Some(true)
            || body_json.get("deviceIds").and_then(Value::as_str) == Some("all")
        {
            guard.devices.keys()
        } else if let Some(arr) = body_json.get("deviceIds").and_then(Value::as_array) {
            arr.iter()
                .filter_map(|v| v.as_str().map(str::to_string))
                .collect()
        } else {
            Vec::new()
        };
        if targets.is_empty() {
            return json_response(
                StatusCode::BAD_REQUEST,
                &json!({"error": "No target device IDs specified"}),
            );
        }
        let mut count = 0usize;
        let mut updates = Map::new();
        updates.insert("maintenanceAffected".into(), Value::Bool(is_affected));
        for tid in targets {
            if guard.update_device(&tid, &updates).is_some() {
                count += 1;
            }
        }
        let verb = if is_affected {
            "marked as affected by"
        } else {
            "exempted from"
        };
        guard.log_event(
            "MAINTENANCE_BATCH",
            "Fleet",
            &format!("{count} devices {verb} maintenance mode"),
            "info",
        );
        guard.save_local_backup();
        return json_response(
            StatusCode::OK,
            &json!({"success": true, "count": count, "affected": is_affected}),
        );
    }

    if let Some(rest) = decoded_path.strip_prefix("/api/admin/devices/") {
        let parts: Vec<&str> = rest.split('/').collect();
        if parts.len() == 2 && !parts[0].is_empty() {
            let id = parts[0];
            let action = parts[1];
            match (&method, action) {
                (&Method::POST, "toggle") => {
                    if !admin_ok {
                        return unauthorized();
                    }
                    let Some(dev) = guard.devices.get(id).cloned() else {
                        return json_response(
                            StatusCode::NOT_FOUND,
                            &json!({"error": "Device not found"}),
                        );
                    };
                    let new_status = if dev.get("status").and_then(Value::as_str) == Some("allowed")
                    {
                        "blocked"
                    } else {
                        "allowed"
                    };
                    let reason = if new_status == "blocked" {
                        body_json
                            .get("reason")
                            .and_then(Value::as_str)
                            .filter(|s| !s.is_empty())
                            .unwrap_or("Access revoked by administrator")
                            .to_string()
                    } else {
                        String::new()
                    };
                    let mut updates = Map::new();
                    updates.insert("status".into(), Value::String(new_status.into()));
                    updates.insert("blockReason".into(), Value::String(reason));
                    let updated = guard.update_device(id, &updates).unwrap_or(Value::Null);
                    guard.save_local_backup();
                    return json_response(
                        StatusCode::OK,
                        &json!({"success": true, "device": updated}),
                    );
                }
                (&Method::POST, "update") => {
                    if !admin_ok {
                        return unauthorized();
                    }
                    let Some(updated) = guard.update_device(id, &body_json) else {
                        return json_response(
                            StatusCode::NOT_FOUND,
                            &json!({"error": "Device not found"}),
                        );
                    };
                    guard.save_local_backup();
                    return json_response(
                        StatusCode::OK,
                        &json!({"success": true, "device": updated}),
                    );
                }
                (&Method::POST, "maintenance") => {
                    if !admin_ok {
                        return unauthorized();
                    }
                    if guard.devices.get(id).is_none() {
                        return json_response(
                            StatusCode::NOT_FOUND,
                            &json!({"error": "Device not found"}),
                        );
                    }
                    let affected = body_json
                        .get("affected")
                        .and_then(Value::as_bool)
                        .unwrap_or(false);
                    let mut updates = Map::new();
                    updates.insert("maintenanceAffected".into(), Value::Bool(affected));
                    let updated = guard.update_device(id, &updates).unwrap_or(Value::Null);
                    guard.save_local_backup();
                    return json_response(
                        StatusCode::OK,
                        &json!({"success": true, "device": updated}),
                    );
                }
                (&Method::POST, "command") => {
                    if !admin_ok {
                        return unauthorized();
                    }
                    let cmd = body_json
                        .get("command")
                        .and_then(Value::as_str)
                        .unwrap_or("");
                    if cmd.is_empty() {
                        return json_response(
                            StatusCode::BAD_REQUEST,
                            &json!({"error": "Missing command parameter"}),
                        );
                    }
                    let Some(existing) = guard.devices.get_mut(id) else {
                        return json_response(
                            StatusCode::NOT_FOUND,
                            &json!({"error": "Device not found"}),
                        );
                    };
                    let mut model_name = String::new();
                    let mut short_id = String::new();
                    if let Some(map) = existing.as_object_mut() {
                        model_name = map
                            .get("deviceModel")
                            .and_then(Value::as_str)
                            .unwrap_or("")
                            .to_string();
                        short_id = map
                            .get("id")
                            .and_then(Value::as_str)
                            .unwrap_or("")
                            .chars()
                            .take(8)
                            .collect();
                        let cmds = map
                            .entry("pendingCommands")
                            .or_insert_with(|| Value::Array(Vec::new()));
                        if let Some(arr) = cmds.as_array_mut()
                            && !arr.iter().any(|v| v.as_str() == Some(cmd))
                        {
                            arr.push(Value::String(cmd.to_string()));
                        }
                    }
                    let updated = guard.devices.get(id).cloned().unwrap_or(Value::Null);
                    guard.log_event(
                        "COMMAND_DISPATCHED",
                        &model_name,
                        &format!("Queued remote action '{cmd}' for device {short_id}"),
                        "info",
                    );
                    guard.save_local_backup();
                    return json_response(
                        StatusCode::OK,
                        &json!({
                            "success": true,
                            "message": format!("Command '{cmd}' queued for device"),
                            "device": updated
                        }),
                    );
                }
                (&Method::POST, "message") => {
                    if !admin_ok {
                        return unauthorized();
                    }
                    let Some(dev) = guard.devices.get(id).cloned() else {
                        return json_response(
                            StatusCode::NOT_FOUND,
                            &json!({"error": "Device not found"}),
                        );
                    };
                    let msg = body_json
                        .get("message")
                        .and_then(Value::as_str)
                        .map(str::trim)
                        .unwrap_or("");
                    if msg.is_empty() {
                        return json_response(
                            StatusCode::BAD_REQUEST,
                            &json!({"error": "Message cannot be empty"}),
                        );
                    }
                    let title = body_json
                        .get("title")
                        .and_then(Value::as_str)
                        .filter(|s| !s.trim().is_empty())
                        .unwrap_or("Announcement")
                        .trim()
                        .to_string();
                    let notice_type = body_json
                        .get("type")
                        .and_then(Value::as_str)
                        .filter(|s| !s.is_empty())
                        .unwrap_or("info")
                        .to_string();
                    let action_url = body_json
                        .get("actionUrl")
                        .and_then(Value::as_str)
                        .unwrap_or("")
                        .to_string();
                    let ms = now_millis();
                    let notice = json!({
                        "id": ms.to_string(),
                        "title": title,
                        "message": msg,
                        "type": notice_type,
                        "targetDeviceId": id,
                        "actionUrl": action_url,
                        "createdAt": format_iso_from_millis(ms),
                    });
                    guard
                        .targeted_notices
                        .insert(id.to_string(), notice.clone());
                    let dev_model = dev.get("deviceModel").and_then(Value::as_str).unwrap_or("");
                    let label = body_json
                        .get("title")
                        .and_then(Value::as_str)
                        .filter(|s| !s.is_empty())
                        .unwrap_or(msg);
                    guard.log_event(
                        "NOTICE_TARGETED",
                        dev_model,
                        &format!("Notice sent to device: \"{label}\""),
                        "info",
                    );
                    guard.save_local_backup();
                    return json_response(
                        StatusCode::OK,
                        &json!({"success": true, "notice": notice, "deviceId": id}),
                    );
                }
                _ => {}
            }
        } else if parts.len() == 1 && !parts[0].is_empty() && method == Method::DELETE {
            if !admin_ok {
                return unauthorized();
            }
            let id = parts[0];
            let existed = guard.devices.remove(id);
            let name = existed
                .as_ref()
                .and_then(|d| d.get("deviceModel"))
                .and_then(Value::as_str)
                .unwrap_or(id)
                .to_string();
            guard.targeted_notices.shift_remove(id);
            guard.deleted_device_ids.insert(id.to_string());
            let short_id: String = id.chars().take(8).collect();
            guard.log_event(
                "DEVICE_DELETED",
                &name,
                &format!("Device {short_id} removed from fleet"),
                "warning",
            );
            if existed.is_some() {
                guard.save_local_backup();
            }
            return json_response(StatusCode::OK, &json!({"success": existed.is_some()}));
        }
    }

    if decoded_path == "/api/admin/notice" {
        match method {
            Method::GET => {
                if !admin_ok {
                    return unauthorized();
                }
                let mut targeted = Vec::new();
                for (device_id, notice) in &guard.targeted_notices {
                    let dev = guard.devices.get(device_id);
                    targeted.push(json!({
                        "deviceId": device_id,
                        "deviceModel": dev.and_then(|d| d.get("deviceModel")).and_then(Value::as_str).unwrap_or("Unknown Device"),
                        "customAlias": dev.and_then(|d| d.get("customAlias")).and_then(Value::as_str).unwrap_or(""),
                        "notice": notice,
                    }));
                }
                return json_response(
                    StatusCode::OK,
                    &json!({
                        "success": true,
                        "broadcastNotice": guard.config.get("broadcastNotice").cloned().unwrap_or(Value::Null),
                        "broadcastBanner": guard.config.get("broadcastBanner").and_then(Value::as_str).unwrap_or(""),
                        "targetedNotices": targeted,
                    }),
                );
            }
            Method::POST => {
                if !admin_ok {
                    return unauthorized();
                }
                let clean_msg = body_json
                    .get("message")
                    .and_then(Value::as_str)
                    .unwrap_or("")
                    .trim()
                    .to_string();
                if clean_msg.is_empty() {
                    return json_response(
                        StatusCode::BAD_REQUEST,
                        &json!({"error": "Notice message cannot be empty"}),
                    );
                }
                let clean_title = body_json
                    .get("title")
                    .and_then(Value::as_str)
                    .filter(|s| !s.is_empty())
                    .unwrap_or("Announcement")
                    .trim()
                    .to_string();
                let notice_type = body_json
                    .get("type")
                    .and_then(Value::as_str)
                    .filter(|s| !s.is_empty())
                    .unwrap_or("info")
                    .to_string();
                let target_id = body_json
                    .get("targetDeviceId")
                    .and_then(Value::as_str)
                    .filter(|s| !s.is_empty())
                    .unwrap_or("all")
                    .to_string();
                let action_url = body_json
                    .get("actionUrl")
                    .and_then(Value::as_str)
                    .unwrap_or("")
                    .to_string();
                let ms = now_millis();
                let notice = json!({
                    "id": ms.to_string(),
                    "title": clean_title,
                    "message": clean_msg,
                    "type": notice_type,
                    "targetDeviceId": target_id,
                    "actionUrl": action_url,
                    "createdAt": format_iso_from_millis(ms),
                });
                if target_id != "all" {
                    guard
                        .targeted_notices
                        .insert(target_id.clone(), notice.clone());
                } else {
                    guard
                        .config
                        .insert("broadcastNotice".into(), notice.clone());
                    guard
                        .config
                        .insert("broadcastBanner".into(), Value::String(clean_msg));
                }
                let target_label = if target_id != "all" {
                    let short: String = target_id.chars().take(8).collect();
                    format!("Device {short}")
                } else {
                    "Fleet Broadcast".to_string()
                };
                guard.log_event(
                    "NOTICE_DISPATCHED",
                    &target_label,
                    &format!("Notice posted: \"{clean_title}\""),
                    "info",
                );
                guard.save_local_backup();
                return json_response(
                    StatusCode::OK,
                    &json!({
                        "success": true,
                        "notice": notice,
                        "target": target_id,
                    }),
                );
            }
            Method::DELETE => {
                if !admin_ok {
                    return unauthorized();
                }
                let target_id = query_param(&query, "targetDeviceId")
                    .or_else(|| str_field(&body_json, "targetDeviceId"));
                if let Some(ref tid) = target_id
                    && tid != "all"
                {
                    guard.targeted_notices.shift_remove(tid);
                } else {
                    guard.config.insert("broadcastNotice".into(), Value::Null);
                    guard
                        .config
                        .insert("broadcastBanner".into(), Value::String(String::new()));
                }
                let label = target_id.as_deref().unwrap_or("All");
                guard.log_event(
                    "NOTICE_CLEARED",
                    label,
                    "Notice dismissed by administrator",
                    "info",
                );
                guard.save_local_backup();
                let msg = match target_id.as_deref() {
                    Some(tid) if tid != "all" => format!("Notice for device {tid} cleared."),
                    _ => "Global broadcast notice cleared successfully.".to_string(),
                };
                return json_response(StatusCode::OK, &json!({"success": true, "message": msg}));
            }
            _ => {}
        }
    }

    if method == Method::GET && decoded_path == "/api/admin/logs" {
        if !admin_ok {
            return unauthorized();
        }
        return json_response(
            StatusCode::OK,
            &json!({"success": true, "logs": guard.audit_logs}),
        );
    }

    if method == Method::GET && decoded_path == "/api/admin/export/json" {
        if !admin_ok {
            return unauthorized();
        }
        let devices = guard.get_all_devices();
        let now_str = format_iso_from_millis(now_millis());
        let date_str = &now_str[..10];
        let payload = json!({
            "exportDate": now_str,
            "totalDevices": devices.len(),
            "config": guard.config,
            "devices": devices,
        });
        let pretty = serde_json::to_string_pretty(&payload).unwrap_or_else(|_| "{}".into());
        return Response::builder()
            .status(StatusCode::OK)
            .header(header::ACCESS_CONTROL_ALLOW_ORIGIN, "*")
            .header(header::CONTENT_TYPE, "application/json; charset=utf-8")
            .header(
                header::CONTENT_DISPOSITION,
                format!("attachment; filename=\"softify-fleet-{date_str}.json\""),
            )
            .header(header::ETAG, "\"1\"")
            .body(axum::body::Body::from(pretty))
            .unwrap();
    }

    if method == Method::GET && decoded_path == "/api/admin/export/csv" {
        if !admin_ok {
            return unauthorized();
        }
        let devices = guard.get_all_devices();
        let now_str = format_iso_from_millis(now_millis());
        let date_str = &now_str[..10];
        let mut rows = vec![
            "Device ID,Custom Alias,Commercial Model,SKU Code,Brand,Platform,OS Version,App Version,IP Address,Physical Device,Status,Maintenance Affected,Ping Count,First Seen,Last Seen".to_string()
        ];
        for d in devices {
            let s = |k: &str| d.get(k).and_then(Value::as_str).unwrap_or("");
            let is_phys = if d.get("isPhysicalDevice").and_then(Value::as_bool) != Some(false) {
                "Yes"
            } else {
                "No"
            };
            let is_maint = if d.get("maintenanceAffected").and_then(Value::as_bool) != Some(false) {
                "Affected (Yes)"
            } else {
                "Exempt (No)"
            };
            let pings = d.get("pingCount").and_then(Value::as_i64).unwrap_or(1);
            rows.push(format!(
                "\"{}\",\"{}\",\"{}\",\"{}\",\"{}\",\"{}\",\"{}\",\"{}\",\"{}\",{},\"{}\",{},{},\"{}\",\"{}\"",
                s("id"),
                csv_escape(s("customAlias")),
                csv_escape(s("deviceModel")),
                csv_escape(s("modelCode")),
                csv_escape(s("brand")),
                s("platform"),
                csv_escape(s("osVersion")),
                s("appVersion"),
                s("ipAddress"),
                is_phys,
                s("status"),
                is_maint,
                pings,
                s("firstSeen"),
                s("lastSeen"),
            ));
        }
        return Response::builder()
            .status(StatusCode::OK)
            .header(header::ACCESS_CONTROL_ALLOW_ORIGIN, "*")
            .header(header::CONTENT_TYPE, "text/csv; charset=utf-8")
            .header(
                header::CONTENT_DISPOSITION,
                format!("attachment; filename=\"softify-fleet-{date_str}.csv\""),
            )
            .header(header::ETAG, "\"1\"")
            .body(axum::body::Body::from(rows.join("\r\n")))
            .unwrap();
    }

    if decoded_path == "/api/admin/config" {
        match method {
            Method::GET => {
                if !admin_ok {
                    return unauthorized();
                }
                return json_response(
                    StatusCode::OK,
                    &json!({"success": true, "config": guard.config}),
                );
            }
            Method::POST => {
                if !admin_ok {
                    return unauthorized();
                }
                if let Some(k) = body_json.get("adminKey").and_then(Value::as_str)
                    && !k.trim().is_empty()
                {
                    guard
                        .config
                        .insert("adminKey".into(), Value::String(k.trim().to_string()));
                }
                if let Some(p) = body_json.get("defaultPolicy").filter(|v| !v.is_null()) {
                    guard.config.insert("defaultPolicy".into(), p.clone());
                }
                if let Some(m) = body_json.get("maintenanceMode").filter(|v| !v.is_null()) {
                    guard.config.insert(
                        "maintenanceMode".into(),
                        Value::Bool(m.as_bool().unwrap_or(false)),
                    );
                }
                if let Some(msg) = body_json.get("maintenanceMessage").and_then(Value::as_str) {
                    guard.config.insert(
                        "maintenanceMessage".into(),
                        Value::String(msg.trim().to_string()),
                    );
                }
                if let Some(v) = body_json.get("minAppVersion").and_then(Value::as_str) {
                    guard
                        .config
                        .insert("minAppVersion".into(), Value::String(v.trim().to_string()));
                }
                if let Some(b) = body_json.get("broadcastBanner").filter(|v| !v.is_null()) {
                    guard.config.insert("broadcastBanner".into(), b.clone());
                }
                if let Some(Value::Object(feats)) = body_json.get("features") {
                    let mut cur = guard
                        .config
                        .get("features")
                        .and_then(Value::as_object)
                        .cloned()
                        .unwrap_or_default();
                    for (k, v) in feats {
                        cur.insert(k.clone(), v.clone());
                    }
                    guard.config.insert("features".into(), Value::Object(cur));
                }
                if let Some(hb) = body_json.get("heartbeatIntervalSeconds") {
                    let parsed = hb
                        .as_i64()
                        .or_else(|| hb.as_str().and_then(|s| s.parse().ok()));
                    if let Some(sec) = parsed
                        && sec >= 15
                    {
                        guard
                            .config
                            .insert("heartbeatIntervalSeconds".into(), json!(sec));
                    }
                }
                if let Some(sn) = body_json.get("serverName").and_then(Value::as_str) {
                    guard
                        .config
                        .insert("serverName".into(), Value::String(sn.trim().to_string()));
                }
                let updated = Value::Object(guard.config.clone());
                guard.log_event(
                    "CONFIG_UPDATED",
                    "System",
                    "Fleet configuration and policy parameters updated",
                    "warning",
                );
                guard.save_local_backup();
                return json_response(StatusCode::OK, &json!({"success": true, "config": updated}));
            }
            _ => {}
        }
    }

    if method == Method::POST && decoded_path == "/api/admin/sync-cloud" {
        if !admin_ok {
            return unauthorized();
        }
        guard.log_event(
            "CLOUD_SYNC",
            "GitHub Gist",
            "Fleet re-hydrated from cloud backup",
            "info",
        );
        return json_response(
            StatusCode::OK,
            &json!({
                "success": true,
                "devices": guard.get_all_devices(),
                "stats": guard.get_stats(),
                "config": guard.config,
            }),
        );
    }

    // Static files and SPA fallback (non-/api, non-/health GET/HEAD)
    if (method == Method::GET || method == Method::HEAD)
        && !decoded_path.starts_with("/api")
        && decoded_path != "/health"
    {
        let rel = decoded_path.trim_start_matches('/');
        let target = if rel.is_empty() {
            guard.public_dir.join("index.html")
        } else {
            let candidate = guard.public_dir.join(rel);
            if candidate.is_file() {
                candidate
            } else {
                guard.public_dir.join("index.html")
            }
        };
        if let Ok(bytes) = fs::read(&target) {
            let ct = if target.extension().and_then(|e| e.to_str()) == Some("png") {
                "image/png"
            } else {
                "text/html; charset=UTF-8"
            };
            return Response::builder()
                .status(StatusCode::OK)
                .header(header::ACCEPT_RANGES, "bytes")
                .header(header::ACCESS_CONTROL_ALLOW_ORIGIN, "*")
                .header(header::CACHE_CONTROL, "public, max-age=0")
                .header(header::CONTENT_TYPE, HeaderValue::from_static(ct))
                .header(header::ETAG, "\"1\"")
                .header(header::LAST_MODIFIED, "Wed, 02 Dec 2026 00:00:00 GMT")
                .body(axum::body::Body::from(bytes))
                .unwrap();
        }
    }

    express_404(&method, &raw_path)
}

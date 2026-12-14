use flate2::read::GzDecoder;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::fs;
use std::io::Cursor;
use std::path::{Component, Path, PathBuf};
use tar::Archive;

pub const DEFAULT_OTA_MANIFEST_URL: &str =
    "https://github.com/Sarthak-Cyb3r/softify/releases/download/ui-ota/ui-manifest.json";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OtaManifest {
    pub version: String,
    #[serde(default)]
    pub min_core_version: Option<String>,
    pub url: String,
    pub sha256: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ActiveOtaMeta {
    pub version: String,
    pub entry_js: String,
    pub entry_css: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OtaStatus {
    pub builtin_version: String,
    pub ota_version: Option<String>,
    pub ota_active: bool,
    pub entry_js: Option<String>,
    pub entry_css: Option<String>,
    pub update_available: bool,
    pub last_error: Option<String>,
}

pub struct OtaManager {
    ota_root: PathBuf,
    builtin_version: String,
}

impl OtaManager {
    pub fn new(data_dir: &Path, builtin_version: &str) -> Self {
        Self {
            ota_root: data_dir.join("ota"),
            builtin_version: builtin_version.to_string(),
        }
    }

    fn current_dir(&self) -> PathBuf {
        self.ota_root.join("current")
    }

    fn active_meta_path(&self) -> PathBuf {
        self.ota_root.join("active.json")
    }

    pub fn load_active(&self) -> Option<ActiveOtaMeta> {
        let raw = fs::read_to_string(self.active_meta_path()).ok()?;
        let meta: ActiveOtaMeta = serde_json::from_str(&raw).ok()?;
        if !self.current_dir().join(&meta.entry_js).is_file() {
            return None;
        }
        Some(meta)
    }

    pub fn status(&self, update_available: bool, last_error: Option<String>) -> OtaStatus {
        let active = self.load_active();
        OtaStatus {
            builtin_version: self.builtin_version.clone(),
            ota_version: active.as_ref().map(|a| a.version.clone()),
            ota_active: active.is_some(),
            entry_js: active.as_ref().map(|a| a.entry_js.clone()),
            entry_css: active.and_then(|a| a.entry_css),
            update_available,
            last_error,
        }
    }

    pub fn serve_asset(&self, raw_path: &str) -> Option<(Vec<u8>, &'static str)> {
        let clean = raw_path.trim_start_matches('/').split('?').next().unwrap_or("");
        let rel = if clean.is_empty() { "index.html" } else { clean };
        let rel_path = Path::new(rel);
        if rel_path.is_absolute()
            || rel_path
                .components()
                .any(|c| matches!(c, Component::ParentDir | Component::RootDir | Component::Prefix(_)))
        {
            return None;
        }
        let full = self.current_dir().join(rel_path);
        let bytes = fs::read(&full).ok()?;
        Some((bytes, mime_for_path(&full)))
    }

    pub async fn check_and_install(&self, manifest_url: Option<&str>) -> Result<OtaStatus, String> {
        let url = manifest_url
            .filter(|s| !s.trim().is_empty())
            .map(ToString::to_string)
            .or_else(|| std::env::var("SOFTIFY_OTA_URL").ok())
            .unwrap_or_else(|| DEFAULT_OTA_MANIFEST_URL.to_string());

        let client = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(20))
            .build()
            .map_err(|e| e.to_string())?;

        let resp = client.get(&url).send().await.map_err(|e| e.to_string())?;
        if !resp.status().is_success() {
            return Err(format!("OTA manifest HTTP {}", resp.status()));
        }
        let manifest: OtaManifest = resp.json().await.map_err(|e| e.to_string())?;

        let active_ver = self.load_active().map(|a| a.version);
        if active_ver.as_deref() == Some(manifest.version.as_str())
            || manifest.version == self.builtin_version
        {
            return Ok(self.status(false, None));
        }
        if let Some(min_core) = &manifest.min_core_version {
            if !version_ge(&self.builtin_version, min_core) {
                return Err(format!(
                    "OTA {} requires core >= {}, current is {}",
                    manifest.version, min_core, self.builtin_version
                ));
            }
        }

        let bundle_resp = client
            .get(&manifest.url)
            .send()
            .await
            .map_err(|e| e.to_string())?;
        if !bundle_resp.status().is_success() {
            return Err(format!("OTA bundle HTTP {}", bundle_resp.status()));
        }
        let bytes = bundle_resp.bytes().await.map_err(|e| e.to_string())?;
        verify_sha256(&bytes, &manifest.sha256)?;

        self.install_tar_gz(&manifest.version, &bytes)?;
        Ok(self.status(true, None))
    }

    pub fn install_tar_gz(&self, version: &str, bytes: &[u8]) -> Result<(), String> {
        let staging = self.ota_root.join("staging");
        if staging.exists() {
            let _ = fs::remove_dir_all(&staging);
        }
        fs::create_dir_all(&staging).map_err(|e| e.to_string())?;

        let gz = GzDecoder::new(Cursor::new(bytes));
        let mut archive = Archive::new(gz);
        for entry in archive.entries().map_err(|e| e.to_string())? {
            let mut entry = entry.map_err(|e| e.to_string())?;
            let path = entry.path().map_err(|e| e.to_string())?.into_owned();
            if path.is_absolute()
                || path
                    .components()
                    .any(|c| matches!(c, Component::ParentDir | Component::RootDir | Component::Prefix(_)))
            {
                return Err("unsafe path in OTA archive".into());
            }
            let out_path = staging.join(&path);
            if entry.header().entry_type().is_dir() {
                fs::create_dir_all(&out_path).map_err(|e| e.to_string())?;
            } else {
                if let Some(parent) = out_path.parent() {
                    fs::create_dir_all(parent).map_err(|e| e.to_string())?;
                }
                entry.unpack(&out_path).map_err(|e| e.to_string())?;
            }
        }

        let index_html = fs::read_to_string(staging.join("index.html"))
            .map_err(|_| "OTA bundle missing index.html".to_string())?;
        let (entry_js, entry_css) = parse_index_entries(&index_html)
            .ok_or_else(|| "OTA index.html missing module script entry".to_string())?;
        if !staging.join(&entry_js).is_file() {
            return Err(format!("OTA bundle missing {entry_js}"));
        }

        let current = self.current_dir();
        if current.exists() {
            let _ = fs::remove_dir_all(&current);
        }
        fs::rename(&staging, &current).map_err(|e| e.to_string())?;

        let meta = ActiveOtaMeta {
            version: version.to_string(),
            entry_js,
            entry_css,
        };
        let meta_json = serde_json::to_string_pretty(&meta).map_err(|e| e.to_string())?;
        fs::write(self.active_meta_path(), meta_json).map_err(|e| e.to_string())?;
        Ok(())
    }

    pub fn rollback(&self) -> Result<OtaStatus, String> {
        let _ = fs::remove_file(self.active_meta_path());
        if self.current_dir().exists() {
            fs::remove_dir_all(self.current_dir()).map_err(|e| e.to_string())?;
        }
        Ok(self.status(false, None))
    }
}

pub fn verify_sha256(bytes: &[u8], expected_hex: &str) -> Result<(), String> {
    let digest = Sha256::digest(bytes);
    let actual = digest.iter().map(|b| format!("{b:02x}")).collect::<String>();
    if actual.eq_ignore_ascii_case(expected_hex.trim()) {
        Ok(())
    } else {
        Err(format!(
            "OTA SHA-256 mismatch: expected {}, got {actual}",
            expected_hex.trim()
        ))
    }
}

pub fn parse_index_entries(html: &str) -> Option<(String, Option<String>)> {
    let mut js: Option<String> = None;
    let mut css: Option<String> = None;

    for token in html.split("src=\"").skip(1) {
        if let Some(end) = token.find('"') {
            let val = token[..end].trim_start_matches("./").trim_start_matches('/');
            if val.ends_with(".js") {
                js = Some(val.to_string());
                break;
            }
        }
    }
    for token in html.split("href=\"").skip(1) {
        if let Some(end) = token.find('"') {
            let val = token[..end].trim_start_matches("./").trim_start_matches('/');
            if val.ends_with(".css") {
                css = Some(val.to_string());
                break;
            }
        }
    }

    js.map(|j| (j, css))
}

fn version_ge(actual: &str, min_req: &str) -> bool {
    let parse = |s: &str| -> (u64, u64, u64) {
        let mut parts = s.trim_start_matches('v').split('.');
        let a = parts.next().and_then(|p| p.parse().ok()).unwrap_or(0);
        let b = parts.next().and_then(|p| p.parse().ok()).unwrap_or(0);
        let c = parts.next().and_then(|p| p.parse().ok()).unwrap_or(0);
        (a, b, c)
    };
    parse(actual) >= parse(min_req)
}

fn mime_for_path(path: &Path) -> &'static str {
    match path.extension().and_then(|e| e.to_str()).unwrap_or("") {
        "html" => "text/html; charset=utf-8",
        "js" | "mjs" => "application/javascript; charset=utf-8",
        "css" => "text/css; charset=utf-8",
        "json" => "application/json; charset=utf-8",
        "woff2" => "font/woff2",
        "woff" => "font/woff",
        "ttf" => "font/ttf",
        "svg" => "image/svg+xml",
        "png" => "image/png",
        "jpg" | "jpeg" => "image/jpeg",
        _ => "application/octet-stream",
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use flate2::write::GzEncoder;
    use flate2::Compression;

    #[test]
    fn parse_index_entries_extracts_js_and_css() {
        let html = r#"<html><head><script type="module" crossorigin src="./assets/index-ABC.js"></script><link rel="stylesheet" crossorigin href="./assets/index-XYZ.css"></head></html>"#;
        let (js, css) = parse_index_entries(html).unwrap();
        assert_eq!(js, "assets/index-ABC.js");
        assert_eq!(css.as_deref(), Some("assets/index-XYZ.css"));
    }

    #[test]
    fn install_serve_and_rollback_ota_bundle() {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("softify-ota-test-{nanos}"));
        let mgr = OtaManager::new(&dir, "5.0.0");

        let mut tar_bytes = Vec::new();
        {
            let enc = GzEncoder::new(&mut tar_bytes, Compression::default());
            let mut builder = tar::Builder::new(enc);
            let html = br#"<html><script type="module" src="./assets/app.js"></script><link rel="stylesheet" href="./assets/app.css"></html>"#;
            let mut h1 = tar::Header::new_gnu();
            h1.set_size(html.len() as u64);
            h1.set_mode(0o644);
            h1.set_cksum();
            builder.append_data(&mut h1, "index.html", &html[..]).unwrap();

            let js = b"console.log('ota');";
            let mut h2 = tar::Header::new_gnu();
            h2.set_size(js.len() as u64);
            h2.set_mode(0o644);
            h2.set_cksum();
            builder.append_data(&mut h2, "assets/app.js", &js[..]).unwrap();
            builder.into_inner().unwrap().finish().unwrap();
        }

        let digest = Sha256::digest(&tar_bytes);
        let hex: String = digest.iter().map(|b| format!("{b:02x}")).collect();
        verify_sha256(&tar_bytes, &hex).unwrap();
        assert!(verify_sha256(&tar_bytes, "deadbeef").is_err());

        mgr.install_tar_gz("5.0.1", &tar_bytes).unwrap();
        let st = mgr.status(false, None);
        assert!(st.ota_active);
        assert_eq!(st.ota_version.as_deref(), Some("5.0.1"));
        assert!(mgr.serve_asset("/assets/app.js").is_some());
        assert!(mgr.serve_asset("/../etc/passwd").is_none());

        let rb = mgr.rollback().unwrap();
        assert!(!rb.ota_active);
        let _ = fs::remove_dir_all(dir);
    }
}

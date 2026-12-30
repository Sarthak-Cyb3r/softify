//! Seekable HTTP Range byte source with bounded read-ahead, backoff retry,
//! and transparent URL refresh on 403/410/expiry.

use std::io::{Read, Seek, SeekFrom};
use std::sync::mpsc::{self, Receiver};
use std::sync::{Arc, OnceLock};
use std::time::Duration;
use symphonia::core::io::MediaSource;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum FetchError {
    ExpiredOrForbidden(u16),
    Transient(String),
    Fatal(String),
}

pub trait RangeFetcher: Send + Sync {
    fn content_length(
        &self,
        url: &str,
        headers: &[(String, String)],
    ) -> Result<Option<u64>, FetchError>;
    fn fetch_range(
        &self,
        url: &str,
        headers: &[(String, String)],
        start: u64,
        end_inclusive: u64,
    ) -> Result<Vec<u8>, FetchError>;
}

pub type UrlRefresher =
    Arc<dyn Fn() -> Result<(String, Vec<(String, String)>), String> + Send + Sync>;

pub struct ReqwestRangeFetcher {
    client: OnceLock<reqwest::blocking::Client>,
}

impl Default for ReqwestRangeFetcher {
    fn default() -> Self {
        Self::new()
    }
}

impl ReqwestRangeFetcher {
    pub fn new() -> Self {
        Self {
            client: OnceLock::new(),
        }
    }

    fn client(&self) -> &reqwest::blocking::Client {
        self.client.get_or_init(|| {
            reqwest::blocking::Client::builder()
                .user_agent("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36")
                .pool_idle_timeout(Duration::from_secs(15))
                .tcp_keepalive(Duration::from_secs(10))
                .connect_timeout(Duration::from_secs(8))
                .timeout(Duration::from_secs(12))
                .build()
                .expect("blocking reqwest client")
        })
    }
}

impl RangeFetcher for ReqwestRangeFetcher {
    fn content_length(
        &self,
        url: &str,
        headers: &[(String, String)],
    ) -> Result<Option<u64>, FetchError> {
        let mut req = self.client().head(url);
        for (k, v) in headers {
            req = req.header(k, v);
        }
        if let Ok(resp) = req.send() {
            if resp.status().is_success() {
                let len = resp
                    .headers()
                    .get(reqwest::header::CONTENT_LENGTH)
                    .and_then(|v| v.to_str().ok())
                    .and_then(|s| s.parse::<u64>().ok());
                if len.is_some() {
                    return Ok(len);
                }
            }
        }

        // Many CDNs (e.g. googlevideo.com) reject HEAD with 403/405; probe via 1-byte Range GET.
        let mut get_req = self
            .client()
            .get(url)
            .header(reqwest::header::RANGE, "bytes=0-0");
        for (k, v) in headers {
            get_req = get_req.header(k, v);
        }
        let resp = get_req
            .send()
            .map_err(|e| FetchError::Transient(e.to_string()))?;
        let code = resp.status().as_u16();
        if code == 403 || code == 410 {
            return Err(FetchError::ExpiredOrForbidden(code));
        }
        if !resp.status().is_success() {
            return Err(FetchError::Transient(format!("Range probe HTTP {code}")));
        }
        if let Some(total) = resp
            .headers()
            .get(reqwest::header::CONTENT_RANGE)
            .and_then(|v| v.to_str().ok())
            .and_then(|cr| cr.rsplit('/').next())
            .and_then(|s| s.trim().parse::<u64>().ok())
        {
            return Ok(Some(total));
        }
        let len = resp
            .headers()
            .get(reqwest::header::CONTENT_LENGTH)
            .and_then(|v| v.to_str().ok())
            .and_then(|s| s.parse::<u64>().ok());
        Ok(len)
    }

    fn fetch_range(
        &self,
        url: &str,
        headers: &[(String, String)],
        start: u64,
        end_inclusive: u64,
    ) -> Result<Vec<u8>, FetchError> {
        // Respect caller-provided User-Agent (crucial for googlevideo.com VISIONOS/ANDROID/IOS URLs)
        // and send Range header cleanly without duplicate conflicting UA headers.
        let mut req = self.client().get(url).header(
            reqwest::header::RANGE,
            format!("bytes={start}-{end_inclusive}"),
        );
        for (k, v) in headers {
            if k.eq_ignore_ascii_case("user-agent") {
                req = req.header(reqwest::header::USER_AGENT, v);
            } else {
                req = req.header(k, v);
            }
        }
        let resp = req
            .send()
            .map_err(|e| FetchError::Transient(e.to_string()))?;
        let code = resp.status().as_u16();
        if code == 403 || code == 410 {
            return Err(FetchError::ExpiredOrForbidden(code));
        }
        if code == 429 || code >= 500 {
            return Err(FetchError::Transient(format!("GET HTTP {code}")));
        }
        if code == 416 {
            return Ok(Vec::new());
        }
        if code != 200 && code != 206 {
            return Err(FetchError::Fatal(format!("GET HTTP {code}")));
        }
        let bytes = resp
            .bytes()
            .map(|b| b.to_vec())
            .map_err(|e| FetchError::Transient(e.to_string()))?;
        if code == 200 && start > 0 {
            let offset = start as usize;
            if offset >= bytes.len() {
                return Ok(Vec::new());
            }
            return Ok(bytes[offset..].to_vec());
        }
        Ok(bytes)
    }
}

/// Seekable `MediaSource` backed by a `RangeFetcher` with bounded read-ahead cache,
/// retry backoff, and transparent stream URL refresh.
pub struct RecoverableRangeSource {
    fetcher: Arc<dyn RangeFetcher>,
    url: String,
    headers: Vec<(String, String)>,
    refresher: Option<UrlRefresher>,
    pos: u64,
    total_len: Option<u64>,
    chunk_size: usize,
    max_retries: usize,
    cache_start: u64,
    cache_buf: Vec<u8>,
    ahead: Option<(u64, Receiver<Result<Vec<u8>, FetchError>>)>,
    pub refresh_count: usize,
    pub retry_count: usize,
}

impl RecoverableRangeSource {
    pub fn open(
        fetcher: Arc<dyn RangeFetcher>,
        url: String,
        headers: Vec<(String, String)>,
        refresher: Option<UrlRefresher>,
    ) -> Result<Self, std::io::Error> {
        let mut src = Self {
            fetcher,
            url,
            headers,
            refresher,
            pos: 0,
            total_len: None,
            // 2 MiB chunks with background next-chunk read-ahead eliminate mid-song stalls.
            chunk_size: 2 * 1024 * 1024,
            max_retries: 6,
            cache_start: 0,
            cache_buf: Vec::new(),
            ahead: None,
            refresh_count: 0,
            retry_count: 0,
        };
        src.probe_length()?;
        Ok(src)
    }

    fn spawn_read_ahead(&mut self, next_offset: u64) {
        if let Some(len) = self.total_len {
            if next_offset >= len {
                self.ahead = None;
                return;
            }
        }
        let end = match self.total_len {
            Some(len) => (next_offset + self.chunk_size as u64 - 1).min(len - 1),
            None => next_offset + self.chunk_size as u64 - 1,
        };
        let fetcher = self.fetcher.clone();
        let url = self.url.clone();
        let headers = self.headers.clone();
        let (tx, rx) = mpsc::channel();
        std::thread::spawn(move || {
            let res = fetcher.fetch_range(&url, &headers, next_offset, end);
            let _ = tx.send(res);
        });
        self.ahead = Some((next_offset, rx));
    }

    fn probe_length(&mut self) -> Result<(), std::io::Error> {
        let mut refreshes = 0usize;
        for attempt in 0..=self.max_retries {
            match self.fetcher.content_length(&self.url, &self.headers) {
                Ok(len) => {
                    self.total_len = len;
                    return Ok(());
                }
                Err(FetchError::ExpiredOrForbidden(_)) if refreshes < 3 && self.try_refresh() => {
                    refreshes += 1;
                    continue;
                }
                Err(FetchError::Transient(_)) if attempt < self.max_retries => {
                    self.retry_count += 1;
                    std::thread::sleep(Duration::from_millis(100 * (1 << attempt)));
                }
                Err(e) => return Err(std::io::Error::other(format!("{e:?}"))),
            }
        }
        Err(std::io::Error::other("exhausted HEAD retries"))
    }

    fn try_refresh(&mut self) -> bool {
        let Some(ref refresher) = self.refresher else {
            return false;
        };
        match refresher() {
            Ok((new_url, new_headers)) => {
                self.url = new_url;
                self.headers = new_headers;
                self.ahead = None;
                self.refresh_count += 1;
                true
            }
            Err(_) => false,
        }
    }

    fn fill_cache_at(&mut self, offset: u64) -> Result<usize, std::io::Error> {
        if let Some(len) = self.total_len {
            if offset >= len {
                return Ok(0);
            }
        }

        // Fast path: consume background-prefetched chunk when sequential playback crosses a boundary.
        if let Some((ahead_start, rx)) = self.ahead.take() {
            if ahead_start == offset {
                if let Ok(Ok(bytes)) = rx.recv() {
                    if !bytes.is_empty() {
                        let n = bytes.len();
                        self.cache_start = offset;
                        self.cache_buf = bytes;
                        self.spawn_read_ahead(offset + n as u64);
                        return Ok(n);
                    }
                }
            }
        }

        let end = match self.total_len {
            Some(len) => (offset + self.chunk_size as u64 - 1).min(len - 1),
            None => offset + self.chunk_size as u64 - 1,
        };

        let mut refreshes = 0usize;
        let mut transient_403_retried = false;
        for attempt in 0..=self.max_retries {
            // Force a fresh socket on retries so a dead pooled keep-alive connection never stalls.
            let mut req_headers = self.headers.clone();
            if attempt >= 1 {
                req_headers.retain(|(k, _)| !k.eq_ignore_ascii_case("connection"));
                req_headers.push(("Connection".into(), "close".into()));
            }
            match self
                .fetcher
                .fetch_range(&self.url, &req_headers, offset, end)
            {
                Ok(bytes) => {
                    let n = bytes.len();
                    if n == 0 && self.total_len.is_some_and(|len| offset < len) {
                        if attempt < self.max_retries {
                            self.retry_count += 1;
                            if refreshes < 3 {
                                let _ = self.try_refresh();
                                refreshes += 1;
                            }
                            std::thread::sleep(Duration::from_millis(120 * (1 << attempt)));
                            continue;
                        }
                        return Err(std::io::Error::new(
                            std::io::ErrorKind::UnexpectedEof,
                            "range returned empty before end of stream",
                        ));
                    }
                    self.cache_start = offset;
                    self.cache_buf = bytes;
                    self.spawn_read_ahead(offset + n as u64);
                    return Ok(n);
                }
                Err(FetchError::ExpiredOrForbidden(_)) if refreshes < 3 && self.try_refresh() => {
                    refreshes += 1;
                    continue;
                }
                Err(FetchError::ExpiredOrForbidden(_))
                    if !transient_403_retried && attempt < self.max_retries =>
                {
                    transient_403_retried = true;
                    self.retry_count += 1;
                    std::thread::sleep(Duration::from_millis(150));
                    continue;
                }
                Err(FetchError::Transient(_)) if attempt < self.max_retries => {
                    self.retry_count += 1;
                    std::thread::sleep(Duration::from_millis(100 * (1 << attempt)));
                }
                Err(e) => return Err(std::io::Error::other(format!("{e:?}"))),
            }
        }
        Err(std::io::Error::other("exhausted range retries"))
    }
}

impl Read for RecoverableRangeSource {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        if buf.is_empty() {
            return Ok(0);
        }
        if let Some(len) = self.total_len {
            if self.pos >= len {
                return Ok(0);
            }
        }

        let cache_end = self.cache_start + self.cache_buf.len() as u64;
        if self.pos < self.cache_start || self.pos >= cache_end {
            let fetched = self.fill_cache_at(self.pos)?;
            if fetched == 0 {
                return Ok(0);
            }
        }

        let in_cache = (self.pos - self.cache_start) as usize;
        let available = self.cache_buf.len() - in_cache;
        let to_copy = available.min(buf.len());
        buf[..to_copy].copy_from_slice(&self.cache_buf[in_cache..in_cache + to_copy]);
        self.pos += to_copy as u64;
        Ok(to_copy)
    }
}

impl Seek for RecoverableRangeSource {
    fn seek(&mut self, pos: SeekFrom) -> std::io::Result<u64> {
        let next = match pos {
            SeekFrom::Start(p) => p as i64,
            SeekFrom::Current(d) => self.pos as i64 + d,
            SeekFrom::End(d) => {
                let len = self.total_len.ok_or_else(|| {
                    std::io::Error::new(std::io::ErrorKind::Unsupported, "unknown length")
                })?;
                len as i64 + d
            }
        };
        if next < 0 {
            return Err(std::io::Error::new(
                std::io::ErrorKind::InvalidInput,
                "negative seek",
            ));
        }
        self.pos = next as u64;
        Ok(self.pos)
    }
}

impl MediaSource for RecoverableRangeSource {
    fn is_seekable(&self) -> bool {
        self.total_len.is_some()
    }

    fn byte_len(&self) -> Option<u64> {
        self.total_len
    }
}

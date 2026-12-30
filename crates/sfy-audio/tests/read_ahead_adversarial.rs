use sfy_audio::source::{FetchError, RangeFetcher, RecoverableRangeSource};
use std::io::Read;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

struct PrefetchTrackingFetcher {
    data: Vec<u8>,
    chunk_calls: AtomicUsize,
    saw_connection_close_on_retry: AtomicBool,
    fail_second_once: AtomicBool,
}

impl RangeFetcher for PrefetchTrackingFetcher {
    fn content_length(
        &self,
        _url: &str,
        _headers: &[(String, String)],
    ) -> Result<Option<u64>, FetchError> {
        Ok(Some(self.data.len() as u64))
    }

    fn fetch_range(
        &self,
        _url: &str,
        headers: &[(String, String)],
        start: u64,
        end_inclusive: u64,
    ) -> Result<Vec<u8>, FetchError> {
        let idx = self.chunk_calls.fetch_add(1, Ordering::SeqCst);
        if start > 0 && idx == 1 && self.fail_second_once.swap(true, Ordering::SeqCst) {
            return Err(FetchError::Transient("stale keep-alive reset".into()));
        }
        if headers
            .iter()
            .any(|(k, v)| k.eq_ignore_ascii_case("connection") && v.eq_ignore_ascii_case("close"))
        {
            self.saw_connection_close_on_retry
                .store(true, Ordering::SeqCst);
        }
        let s = start as usize;
        if s >= self.data.len() {
            return Ok(Vec::new());
        }
        let e = (end_inclusive as usize + 1).min(self.data.len());
        Ok(self.data[s..e].to_vec())
    }
}

#[test]
fn read_ahead_prefetches_next_chunk_across_5mb_stream() {
    let data: Vec<u8> = (0..(5 * 1024 * 1024)).map(|i| (i % 251) as u8).collect();
    let fetcher = Arc::new(PrefetchTrackingFetcher {
        data: data.clone(),
        chunk_calls: AtomicUsize::new(0),
        saw_connection_close_on_retry: AtomicBool::new(false),
        fail_second_once: AtomicBool::new(false),
    });

    let mut src = RecoverableRangeSource::open(
        fetcher.clone(),
        "https://test.invalid/song.m4a".into(),
        vec![],
        None,
    )
    .unwrap();

    let mut first = vec![0u8; 4096];
    src.read_exact(&mut first).unwrap();
    // Wait briefly so background read-ahead fetches chunk 1 before chunk 0 finishes.
    std::thread::sleep(Duration::from_millis(80));
    assert!(
        fetcher.chunk_calls.load(Ordering::SeqCst) >= 2,
        "chunk 1 must be prefetched in background while reading chunk 0"
    );

    let start = Instant::now();
    let mut rest = Vec::new();
    src.read_to_end(&mut rest).unwrap();
    assert!(start.elapsed() < Duration::from_secs(5));
    first.extend(rest);
    assert_eq!(first, data);
}

#[test]
fn retry_forces_connection_close_header() {
    struct AlwaysFailFirst {
        data: Vec<u8>,
        calls: AtomicUsize,
        saw_close: AtomicBool,
    }
    impl RangeFetcher for AlwaysFailFirst {
        fn content_length(
            &self,
            _url: &str,
            _headers: &[(String, String)],
        ) -> Result<Option<u64>, FetchError> {
            Ok(Some(self.data.len() as u64))
        }
        fn fetch_range(
            &self,
            _url: &str,
            headers: &[(String, String)],
            start: u64,
            end_inclusive: u64,
        ) -> Result<Vec<u8>, FetchError> {
            let n = self.calls.fetch_add(1, Ordering::SeqCst);
            if n == 0 {
                return Err(FetchError::Transient("dead socket".into()));
            }
            if headers
                .iter()
                .any(|(k, v)| k.eq_ignore_ascii_case("connection") && v.eq_ignore_ascii_case("close"))
            {
                self.saw_close.store(true, Ordering::SeqCst);
            }
            let s = start as usize;
            let e = (end_inclusive as usize + 1).min(self.data.len());
            Ok(self.data[s..e].to_vec())
        }
    }

    let fetcher = Arc::new(AlwaysFailFirst {
        data: vec![7u8; 64 * 1024],
        calls: AtomicUsize::new(0),
        saw_close: AtomicBool::new(false),
    });
    let mut src = RecoverableRangeSource::open(
        fetcher.clone(),
        "https://test.invalid/retry.m4a".into(),
        vec![],
        None,
    )
    .unwrap();
    let mut out = Vec::new();
    src.read_to_end(&mut out).unwrap();
    assert_eq!(out.len(), 64 * 1024);
    assert!(
        fetcher.saw_close.load(Ordering::SeqCst),
        "retry must send Connection: close to avoid wedged sockets"
    );
}

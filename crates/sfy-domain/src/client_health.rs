//! Adaptive EWMA latency + success-rate circuit breaker for InnerTube clients
//! (inspired by Mochy's `AdaptiveClientHealth`). Pure Rust, zero IO.

use std::collections::HashMap;
use std::sync::Mutex;
use std::time::{Duration, Instant};

#[derive(Default)]
struct ClientStats {
    ewma_latency_ms: f32,
    ewma_success: f32,
    consecutive_failures: u32,
    samples: u32,
    cooldown_until: Option<Instant>,
}

pub struct AdaptiveClientHealth {
    stats: Mutex<HashMap<String, ClientStats>>,
}

impl Default for AdaptiveClientHealth {
    fn default() -> Self {
        Self::new()
    }
}

impl AdaptiveClientHealth {
    pub fn new() -> Self {
        Self {
            stats: Mutex::new(HashMap::new()),
        }
    }

    fn score(st: Option<&ClientStats>, default_rank: usize) -> f32 {
        let prior_boost = (10usize.saturating_sub(default_rank) as f32) * 0.02;
        let Some(st) = st else {
            return 0.75 + prior_boost;
        };
        if st.samples == 0 {
            return 0.75 + prior_boost;
        }
        let latency_factor = (1.0 - (st.ewma_latency_ms / 6000.0)).clamp(0.15, 1.0);
        0.72 * st.ewma_success + 0.28 * latency_factor + prior_boost
    }

    pub fn order_clients(&self, clients: &[String]) -> Vec<String> {
        let now = Instant::now();
        let guard = self.stats.lock().unwrap();
        let mut healthy: Vec<(usize, String)> = Vec::new();
        let mut cooling: Vec<(Instant, String)> = Vec::new();

        for (idx, c) in clients.iter().enumerate() {
            if let Some(until) = guard.get(c).and_then(|s| s.cooldown_until) {
                if now < until {
                    cooling.push((until, c.clone()));
                    continue;
                }
            }
            healthy.push((idx, c.clone()));
        }

        healthy.sort_by(|a, b| {
            let sa = Self::score(guard.get(&a.1), a.0);
            let sb = Self::score(guard.get(&b.1), b.0);
            sb.partial_cmp(&sa).unwrap_or(std::cmp::Ordering::Equal)
        });

        if !healthy.is_empty() {
            let mut out: Vec<String> = healthy.into_iter().map(|(_, c)| c).collect();
            out.extend(cooling.into_iter().map(|(_, c)| c));
            return out;
        }

        cooling.sort_by_key(|(until, _)| *until);
        cooling.into_iter().map(|(_, c)| c).collect()
    }

    pub fn record_success(&self, client: &str, latency_ms: u64) {
        let mut guard = self.stats.lock().unwrap();
        let st = guard.entry(client.to_owned()).or_default();
        let ms = (latency_ms as f32).clamp(20.0, 15_000.0);
        st.ewma_latency_ms = if st.samples == 0 {
            ms
        } else {
            st.ewma_latency_ms * 0.72 + ms * 0.28
        };
        st.ewma_success = if st.samples == 0 {
            1.0
        } else {
            st.ewma_success * 0.75 + 0.25
        };
        st.consecutive_failures = 0;
        st.cooldown_until = None;
        st.samples += 1;
    }

    pub fn record_failure(&self, client: &str, login_required: bool) {
        let mut guard = self.stats.lock().unwrap();
        let st = guard.entry(client.to_owned()).or_default();
        st.ewma_success = if st.samples == 0 {
            0.0
        } else {
            st.ewma_success * 0.70
        };
        st.consecutive_failures += 1;
        st.samples += 1;
        let base_sec: u64 = if login_required { 45 } else { 15 };
        let shift = (st.consecutive_failures - 1).min(4);
        let backoff = (base_sec * (1u64 << shift)).min(600);
        st.cooldown_until = Some(Instant::now() + Duration::from_secs(backoff));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn failing_client_moves_behind_healthy_client() {
        let h = AdaptiveClientHealth::new();
        h.record_failure("A", true);
        h.record_success("B", 120);
        let ordered = h.order_clients(&["A".into(), "B".into()]);
        assert_eq!(ordered[0], "B");
    }
}

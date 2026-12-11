use std::sync::{
    atomic::{AtomicBool, Ordering},
    Arc,
};
use std::time::Duration;

uniffi::setup_scaffolding!();

#[uniffi::export(callback_interface)]
pub trait SpikeListener: Send + Sync {
    fn on_event(&self, message: String);
}

#[derive(uniffi::Object)]
pub struct SoftifySpike {
    running: Arc<AtomicBool>,
}

#[uniffi::export]
impl SoftifySpike {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            running: Arc::new(AtomicBool::new(false)),
        })
    }

    pub fn ping(&self, input: String) -> String {
        format!("softify_spike pong: {input}")
    }

    pub fn start_ticker(&self, listener: Box<dyn SpikeListener>) {
        if self.running.swap(true, Ordering::SeqCst) {
            return;
        }
        let running = self.running.clone();
        std::thread::spawn(move || {
            let mut tick = 0u64;
            while running.load(Ordering::SeqCst) {
                tick += 1;
                listener.on_event(format!("rust-tick #{tick}"));
                std::thread::sleep(Duration::from_millis(500));
            }
        });
    }

    pub fn stop_ticker(&self) {
        self.running.store(false, Ordering::SeqCst);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Mutex;

    struct TestListener(Arc<Mutex<Vec<String>>>);
    impl SpikeListener for TestListener {
        fn on_event(&self, message: String) {
            self.0.lock().unwrap().push(message);
        }
    }

    #[test]
    fn ping_and_ticker_work() {
        let spike = SoftifySpike::new();
        assert_eq!(spike.ping("hello".into()), "softify_spike pong: hello");

        let events = Arc::new(Mutex::new(Vec::new()));
        spike.start_ticker(Box::new(TestListener(events.clone())));
        std::thread::sleep(Duration::from_millis(120));
        spike.stop_ticker();
        assert!(!events.lock().unwrap().is_empty());
    }
}

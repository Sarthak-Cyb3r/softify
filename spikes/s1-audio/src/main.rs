use reqwest::blocking::Client;
use rtrb::RingBuffer;
use std::io::{Read, Seek, SeekFrom};
use std::time::{Duration, Instant};
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::DecoderOptions;
use symphonia::core::formats::FormatOptions;
use symphonia::core::io::{MediaSource, MediaSourceStream};
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;

struct HttpRangeSource {
    client: Client,
    url: String,
    pos: u64,
    len: u64,
}

impl HttpRangeSource {
    fn open(url: &str) -> Result<Self, Box<dyn std::error::Error>> {
        let client = Client::builder()
            .user_agent("Softify-S1/0.1")
            .timeout(Duration::from_secs(15))
            .build()?;
        let head = client.head(url).send()?;
        let len = head
            .headers()
            .get(reqwest::header::CONTENT_LENGTH)
            .and_then(|v| v.to_str().ok())
            .and_then(|s| s.parse::<u64>().ok())
            .ok_or("Missing Content-Length")?;
        Ok(Self {
            client,
            url: url.to_string(),
            pos: 0,
            len,
        })
    }
}

impl Read for HttpRangeSource {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        if self.pos >= self.len || buf.is_empty() {
            return Ok(0);
        }
        let end = (self.pos + buf.len() as u64 - 1).min(self.len - 1);
        let range = format!("bytes={}-{}", self.pos, end);
        let mut resp = self
            .client
            .get(&self.url)
            .header(reqwest::header::RANGE, range)
            .send()
            .map_err(std::io::Error::other)?;
        let n = resp.read(buf)?;
        self.pos += n as u64;
        Ok(n)
    }
}

impl Seek for HttpRangeSource {
    fn seek(&mut self, pos: SeekFrom) -> std::io::Result<u64> {
        let next = match pos {
            SeekFrom::Start(p) => p as i64,
            SeekFrom::Current(d) => self.pos as i64 + d,
            SeekFrom::End(d) => self.len as i64 + d,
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

impl MediaSource for HttpRangeSource {
    fn is_seekable(&self) -> bool {
        true
    }
    fn byte_len(&self) -> Option<u64> {
        Some(self.len)
    }
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let url = std::env::args()
        .nth(1)
        .ok_or("Usage: s1-audio <stream_url> [max_seconds]")?;
    let max_secs: f64 = std::env::args()
        .nth(2)
        .and_then(|s| s.parse().ok())
        .unwrap_or(10.0);

    let t0 = Instant::now();
    let source = HttpRangeSource::open(&url)?;
    let mss = MediaSourceStream::new(Box::new(source), Default::default());

    let mut hint = Hint::new();
    if url.contains(".mp4") || url.contains(".m4a") {
        hint.with_extension("mp4");
    } else if url.contains(".mp3") {
        hint.with_extension("mp3");
    } else if url.contains(".flac") {
        hint.with_extension("flac");
    }

    let probed = symphonia::default::get_probe().format(
        &hint,
        mss,
        &FormatOptions::default(),
        &MetadataOptions::default(),
    )?;
    let mut format = probed.format;
    let track = format
        .default_track()
        .ok_or("No default audio track")?
        .clone();

    let sample_rate = track.codec_params.sample_rate.unwrap_or(44100);
    let channels = track.codec_params.channels.map(|c| c.count()).unwrap_or(2);
    println!(
        "Probed: codec={:?}, sample_rate={}Hz, channels={}, probe_ms={}",
        track.codec_params.codec,
        sample_rate,
        channels,
        t0.elapsed().as_millis()
    );

    let mut decoder =
        symphonia::default::get_codecs().make(&track.codec_params, &DecoderOptions::default())?;

    let (mut prod, mut cons) = RingBuffer::<f32>::new(sample_rate as usize * channels * 2);
    let mut decoded_frames = 0u64;
    let target_frames = (max_secs * sample_rate as f64) as u64;
    let mut sample_buf: Option<SampleBuffer<f32>> = None;

    #[cfg(feature = "cpal-out")]
    let _stream = {
        use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
        let host = cpal::default_host();
        let device = host.default_output_device().ok_or("No cpal output device")?;
        let config = cpal::StreamConfig {
            channels: channels as u16,
            sample_rate: cpal::SampleRate(sample_rate),
            buffer_size: cpal::BufferSize::Default,
        };
        let stream = device.build_output_stream(
            &config,
            move |data: &mut [f32], _| {
                for out in data.iter_mut() {
                    *out = cons.pop().unwrap_or(0.0);
                }
            },
            |err| eprintln!("cpal error: {err}"),
            None,
        )?;
        stream.play()?;
        stream
    };

    while decoded_frames < target_frames {
        let packet = match format.next_packet() {
            Ok(p) => p,
            Err(_) => break,
        };
        if packet.track_id() != track.id {
            continue;
        }
        let decoded = decoder.decode(&packet)?;
        let spec = *decoded.spec();
        let frames = decoded.frames() as u64;
        let sb = sample_buf.get_or_insert_with(|| SampleBuffer::<f32>::new(frames, spec));
        sb.copy_interleaved_ref(decoded);

        for &s in sb.samples() {
            while prod.push(s).is_err() {
                #[cfg(not(feature = "cpal-out"))]
                {
                    let _ = cons.pop();
                }
                #[cfg(feature = "cpal-out")]
                std::thread::sleep(Duration::from_millis(2));
            }
        }
        decoded_frames += frames;
    }

    println!(
        "Decoded {decoded_frames} frames ({:.2}s) in {}ms",
        decoded_frames as f64 / sample_rate as f64,
        t0.elapsed().as_millis()
    );
    Ok(())
}

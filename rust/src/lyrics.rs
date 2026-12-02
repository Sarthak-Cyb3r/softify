use crate::models::{LyricLine, LyricWord, SyncedLyrics};
use quick_xml::events::{BytesStart, Event};
use quick_xml::Reader;

#[derive(Clone, Debug)]
struct SpanInfo {
    text: String,
    start_time: f64,
    end_time: f64,
    has_trailing_space: bool,
}

#[derive(Clone, Debug)]
pub struct ParsedWord {
    pub text: String,
    pub start_time: f64,
    pub end_time: f64,
    pub has_trailing_space: bool,
}

#[derive(Clone, Debug)]
pub struct ParsedLine {
    pub text: String,
    pub start_time: f64,
    pub words: Vec<ParsedWord>,
    pub agent: Option<String>,
    pub is_background: bool,
    pub background_lines: Vec<ParsedLine>,
}

/// Parses TTML timestamps (`00:01.500`, `01:00:01.500`, `1.5s`, `2000ms`, `1.5m`, `1h`, `2.5`).
pub fn parse_time(time: &str) -> f64 {
    let t = time.trim();
    if let Some(c1) = t.find(':') {
        let c2 = t.rfind(':').unwrap_or(c1);
        if c1 == c2 {
            let min = t[..c1].parse::<i64>().unwrap_or(0) as f64;
            let sec = t[c1 + 1..].parse::<f64>().unwrap_or(0.0);
            return min * 60.0 + sec;
        }
        let hours = t[..c1].parse::<i64>().unwrap_or(0) as f64;
        let min = t[c1 + 1..c2].parse::<i64>().unwrap_or(0) as f64;
        let sec = t[c2 + 1..].parse::<f64>().unwrap_or(0.0);
        return hours * 3600.0 + min * 60.0 + sec;
    }
    if let Some(num) = t.strip_suffix("ms") {
        return num.parse::<f64>().unwrap_or(0.0) / 1000.0;
    }
    if let Some(num) = t.strip_suffix('m') {
        return num.parse::<f64>().unwrap_or(0.0) * 60.0;
    }
    if let Some(num) = t.strip_suffix('h') {
        return num.parse::<f64>().unwrap_or(0.0) * 3600.0;
    }
    let s = t.strip_suffix('s').unwrap_or(t);
    s.parse::<f64>().unwrap_or(0.0)
}

pub fn format_lrc_time(time: f64) -> String {
    let total_ms = (time.max(0.0) * 1000.0).round() as u64;
    let m = total_ms / 60_000;
    let s = (total_ms % 60_000) / 1000;
    let c = (total_ms % 1000) / 10;
    format!("[{m:02}:{s:02}.{c:02}]")
}

#[derive(Clone, Debug)]
struct XmlElem {
    local_name: String,
    attrs: Vec<(String, String)>,
    children: Vec<XmlNode>,
}

#[derive(Clone, Debug)]
enum XmlNode {
    Elem(XmlElem),
    Text(String),
}

impl XmlElem {
    fn attr(&self, local: &str) -> Option<&str> {
        self.attrs
            .iter()
            .find(|(k, _)| k == local)
            .map(|(_, v)| v.as_str())
    }

    fn find_child(&self, local: &str) -> Option<&XmlElem> {
        self.children.iter().find_map(|c| match c {
            XmlNode::Elem(e) if e.local_name == local => Some(e),
            _ => None,
        })
    }

    fn inner_text(&self) -> String {
        let mut out = String::new();
        for c in &self.children {
            match c {
                XmlNode::Text(t) => out.push_str(t),
                XmlNode::Elem(e) => out.push_str(&e.inner_text()),
            }
        }
        out
    }
}

fn local_name_of(raw: &[u8]) -> String {
    let s = std::str::from_utf8(raw).unwrap_or("");
    s.rsplit(':').next().unwrap_or(s).to_string()
}

fn parse_attrs(start: &BytesStart<'_>) -> Vec<(String, String)> {
    let mut attrs = Vec::new();
    for a in start.attributes().flatten() {
        let key = local_name_of(a.key.as_ref());
        let val = a
            .unescape_value()
            .map(|v| v.into_owned())
            .unwrap_or_default();
        attrs.push((key, val));
    }
    attrs
}

fn parse_xml_dom(xml: &str) -> Option<XmlElem> {
    let mut reader = Reader::from_str(xml);
    let mut stack: Vec<XmlElem> = Vec::new();
    let mut root: Option<XmlElem> = None;

    loop {
        match reader.read_event() {
            Ok(Event::Start(e)) => {
                stack.push(XmlElem {
                    local_name: local_name_of(e.name().as_ref()),
                    attrs: parse_attrs(&e),
                    children: Vec::new(),
                });
            }
            Ok(Event::Empty(e)) => {
                let elem = XmlElem {
                    local_name: local_name_of(e.name().as_ref()),
                    attrs: parse_attrs(&e),
                    children: Vec::new(),
                };
                if let Some(parent) = stack.last_mut() {
                    parent.children.push(XmlNode::Elem(elem));
                } else {
                    root = Some(elem);
                }
            }
            Ok(Event::Text(t)) => {
                if let Some(parent) = stack.last_mut() {
                    if let Ok(txt) = t.unescape() {
                        parent.children.push(XmlNode::Text(txt.into_owned()));
                    }
                }
            }
            Ok(Event::End(_)) => {
                if let Some(done) = stack.pop() {
                    if let Some(parent) = stack.last_mut() {
                        parent.children.push(XmlNode::Elem(done));
                    } else {
                        root = Some(done);
                    }
                }
            }
            Ok(Event::Eof) => break,
            Err(_) => return None,
            _ => {}
        }
    }
    root
}

fn merge_spans_into_words(span_infos: &[SpanInfo]) -> Vec<ParsedWord> {
    if span_infos.is_empty() {
        return Vec::new();
    }
    let mut words = Vec::new();
    let mut text = span_infos[0].text.clone();
    let mut start = span_infos[0].start_time;
    let mut end = span_infos[0].end_time;

    for i in 1..span_infos.len() {
        let prev = &span_infos[i - 1];
        let curr = &span_infos[i];
        if prev.has_trailing_space && !prev.text.ends_with('-') {
            words.push(ParsedWord {
                text,
                start_time: start,
                end_time: end,
                has_trailing_space: true,
            });
            text = curr.text.clone();
            start = curr.start_time;
            end = curr.end_time;
        } else {
            text.push_str(&curr.text);
            end = curr.end_time;
        }
    }

    words.push(ParsedWord {
        text,
        start_time: start,
        end_time: end,
        has_trailing_space: span_infos.last().is_some_and(|s| s.has_trailing_space),
    });

    words
        .into_iter()
        .filter_map(|mut w| {
            let trimmed = w.text.trim().to_string();
            if trimmed.is_empty() {
                None
            } else {
                w.text = trimmed;
                Some(w)
            }
        })
        .collect()
}

fn build_line_text(words: &[ParsedWord]) -> String {
    let mut sb = String::new();
    for (i, w) in words.iter().enumerate() {
        sb.push_str(&w.text);
        if w.has_trailing_space && !w.text.ends_with('-') && i + 1 < words.len() {
            sb.push(' ');
        }
    }
    sb.trim().to_string()
}

fn direct_text(el: &XmlElem) -> String {
    let mut sb = String::new();
    for c in &el.children {
        match c {
            XmlNode::Text(t) => sb.push_str(t),
            XmlNode::Elem(e) if e.local_name == "span" => {
                let role = e.attr("role");
                if !matches!(role, Some("x-bg" | "x-translation" | "x-roman")) {
                    sb.push_str(&e.inner_text());
                }
            }
            _ => {}
        }
    }
    sb
}

fn parse_word_span(
    span: &XmlElem,
    offset: f64,
    span_infos: &mut Vec<SpanInfo>,
    idx: usize,
    siblings: &[XmlNode],
) {
    let (Some(begin), Some(end)) = (span.attr("begin"), span.attr("end")) else {
        return;
    };
    if begin.is_empty() || end.is_empty() {
        return;
    }
    let text = span.inner_text();
    let mut space = text.chars().last().is_some_and(|c| c.is_whitespace());
    if !space && idx + 1 < siblings.len() {
        if let XmlNode::Text(next) = &siblings[idx + 1] {
            if next.chars().next().is_some_and(|c| c.is_whitespace()) {
                space = true;
            }
        }
    }
    span_infos.push(SpanInfo {
        text,
        start_time: parse_time(begin) + offset,
        end_time: parse_time(end) + offset,
        has_trailing_space: space,
    });
}

fn parse_background_span(span: &XmlElem, parent_start: f64, offset: f64) -> ParsedLine {
    let start = span
        .attr("begin")
        .filter(|s| !s.is_empty())
        .map(|b| parse_time(b) + offset)
        .unwrap_or(parent_start);
    let mut span_infos = Vec::new();
    let mut has_spans = false;

    for (i, child) in span.children.iter().enumerate() {
        if let XmlNode::Elem(e) = child {
            if e.local_name == "span" {
                has_spans = true;
                if !matches!(e.attr("role"), Some("x-translation" | "x-roman")) {
                    parse_word_span(e, offset, &mut span_infos, i, &span.children);
                }
            }
        }
    }

    if !has_spans {
        return ParsedLine {
            text: span.inner_text().trim().to_string(),
            start_time: start,
            words: Vec::new(),
            agent: None,
            is_background: true,
            background_lines: Vec::new(),
        };
    }

    let words = merge_spans_into_words(&span_infos);
    let text = if words.is_empty() {
        direct_text(span).trim().to_string()
    } else {
        build_line_text(&words)
    };
    ParsedLine {
        text,
        start_time: start,
        words,
        agent: None,
        is_background: true,
        background_lines: Vec::new(),
    }
}

fn parse_p(p: &XmlElem, lines: &mut Vec<ParsedLine>, offset: f64, div_agent: Option<&str>) {
    let begin = p
        .attr("begin")
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .or_else(|| {
            p.children
                .iter()
                .filter_map(|c| match c {
                    XmlNode::Elem(e) if e.local_name == "span" => e
                        .attr("begin")
                        .filter(|s| !s.is_empty())
                        .map(|b| (parse_time(b), b)),
                    _ => None,
                })
                .min_by(|a, b| a.0.total_cmp(&b.0))
                .map(|(_, b)| b.to_string())
        });
    let Some(begin) = begin else {
        return;
    };

    let start_time = parse_time(&begin) + offset;
    let mut span_infos = Vec::new();
    let mut bg_lines = Vec::new();
    let agent = p
        .attr("agent")
        .filter(|s| !s.is_empty())
        .or(div_agent)
        .map(str::to_string);
    let is_p_bg = p.attr("role") == Some("x-bg");

    for (i, child) in p.children.iter().enumerate() {
        if let XmlNode::Elem(e) = child {
            if e.local_name == "span" {
                match e.attr("role") {
                    Some("x-bg") => {
                        if is_p_bg {
                            parse_word_span(e, offset, &mut span_infos, i, &p.children);
                        } else {
                            bg_lines.push(parse_background_span(e, start_time, offset));
                        }
                    }
                    Some("x-translation" | "x-roman") => {}
                    _ => parse_word_span(e, offset, &mut span_infos, i, &p.children),
                }
            }
        }
    }

    let words = merge_spans_into_words(&span_infos);
    let line_text = if words.is_empty() {
        direct_text(p).trim().to_string()
    } else {
        build_line_text(&words)
    };

    let collapsed_bg = if bg_lines.is_empty() {
        Vec::new()
    } else {
        let min_start = bg_lines
            .iter()
            .map(|l| l.start_time)
            .fold(f64::INFINITY, f64::min);
        let text = bg_lines
            .iter()
            .map(|l| l.text.as_str())
            .collect::<Vec<_>>()
            .join(" ");
        let words = bg_lines.iter().flat_map(|l| l.words.clone()).collect();
        vec![ParsedLine {
            text,
            start_time: min_start,
            words,
            agent: None,
            is_background: true,
            background_lines: Vec::new(),
        }]
    };

    if !line_text.is_empty() {
        lines.push(ParsedLine {
            text: line_text,
            start_time,
            words,
            agent,
            is_background: is_p_bg,
            background_lines: collapsed_bg,
        });
    } else if !collapsed_bg.is_empty() {
        lines.extend(collapsed_bg);
    }
}

fn walk(el: &XmlElem, lines: &mut Vec<ParsedLine>, offset: f64, parent_agent: Option<&str>) {
    let mut agent = parent_agent;
    if el.local_name == "div" {
        if let Some(a) = el.attr("agent").filter(|s| !s.is_empty()) {
            agent = Some(a);
        }
    } else if el.local_name == "p" {
        parse_p(el, lines, offset, agent);
        return;
    }

    for child in &el.children {
        if let XmlNode::Elem(e) = child {
            walk(e, lines, offset, agent);
        }
    }
}

/// Parses an Apple Music / TTML XML string into structured [ParsedLine] entries.
pub fn parse_ttml(ttml: &str) -> Vec<ParsedLine> {
    if ttml.trim().is_empty() {
        return Vec::new();
    }
    let Some(root) = parse_xml_dom(ttml) else {
        return Vec::new();
    };
    let offset = root
        .find_child("head")
        .and_then(|h| h.find_child("metadata"))
        .and_then(|m| m.find_child("audio"))
        .and_then(|a| a.attr("lyricOffset"))
        .and_then(|s| s.parse::<f64>().ok())
        .unwrap_or(0.0);
    let Some(body) = root.find_child("body") else {
        return Vec::new();
    };
    let mut lines = Vec::new();
    walk(body, &mut lines, offset, None);
    lines
}

pub fn parsed_to_synced_lyrics(
    track_id: &str,
    parsed: &[ParsedLine],
    provider_name: &str,
) -> SyncedLyrics {
    let mut lyric_lines = Vec::new();
    let mut raw_lrc = String::new();

    for line in parsed {
        raw_lrc.push_str(&format_lrc_time(line.start_time));
        raw_lrc.push_str(&line.text);
        raw_lrc.push('\n');

        let words: Vec<LyricWord> = line
            .words
            .iter()
            .map(|w| {
                let start_ms = (w.start_time.max(0.0) * 1000.0).round() as u64;
                let end_ms = (w.end_time.max(0.0) * 1000.0).round() as u64;
                LyricWord {
                    start_ms,
                    duration_ms: (end_ms > start_ms).then_some(end_ms - start_ms),
                    text: w.text.clone(),
                }
            })
            .collect();

        lyric_lines.push(LyricLine {
            timestamp_ms: (line.start_time.max(0.0) * 1000.0).round() as u64,
            text: line.text.clone(),
            words: (!words.is_empty()).then_some(words),
            agent: line.agent.clone(),
            is_background: line.is_background,
        });

        for bg in &line.background_lines {
            lyric_lines.push(LyricLine {
                timestamp_ms: (bg.start_time.max(0.0) * 1000.0).round() as u64,
                text: bg.text.clone(),
                words: None,
                agent: line.agent.clone(),
                is_background: true,
            });
        }
    }

    lyric_lines.sort_by_key(|l| l.timestamp_ms);
    let has_words = parsed.iter().any(|l| !l.words.is_empty());
    let plain_lyrics = parsed
        .iter()
        .map(|l| l.text.as_str())
        .collect::<Vec<_>>()
        .join("\n");

    SyncedLyrics {
        track_id: track_id.to_string(),
        lines: lyric_lines,
        raw_lrc,
        plain_lyrics,
        sync_type: if has_words {
            "SYLLABLE_SYNCED".to_string()
        } else {
            "LINE_SYNCED".to_string()
        },
        provider_name: provider_name.to_string(),
    }
}

/// Parses standard `[mm:ss.xx] lyric` LRC text into [SyncedLyrics].
pub fn parse_lrc(track_id: &str, lrc: &str, provider_name: &str) -> SyncedLyrics {
    let mut lines = Vec::new();
    let mut plain = Vec::new();

    for raw in lrc.lines() {
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            continue;
        }
        let mut rest = trimmed;
        let mut timestamps = Vec::new();
        while rest.starts_with('[') {
            let Some(close) = rest.find(']') else {
                break;
            };
            let tag = &rest[1..close];
            if tag.contains(':') && tag.chars().next().is_some_and(|c| c.is_ascii_digit()) {
                timestamps.push((parse_time(tag).max(0.0) * 1000.0).round() as u64);
            }
            rest = rest[close + 1..].trim_start();
        }
        if timestamps.is_empty() {
            continue;
        }
        let text = rest.trim().to_string();
        plain.push(text.clone());
        for ts in timestamps {
            lines.push(LyricLine {
                timestamp_ms: ts,
                text: text.clone(),
                words: None,
                agent: None,
                is_background: false,
            });
        }
    }

    lines.sort_by_key(|l| l.timestamp_ms);
    SyncedLyrics {
        track_id: track_id.to_string(),
        lines,
        raw_lrc: lrc.to_string(),
        plain_lyrics: plain.join("\n"),
        sync_type: "LINE_SYNCED".to_string(),
        provider_name: provider_name.to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_ttml_syllables_and_background() {
        let ttml = r#"
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
          <head><metadata><audio lyricOffset="0.5"/></metadata></head>
          <body><div ttm:agent="v1">
            <p begin="00:01.000"><span begin="00:01.000" end="00:01.500">Hel</span><span begin="00:01.500" end="00:02.000">lo </span><span begin="00:02.000" end="00:02.500">world</span><span ttm:role="x-bg" begin="00:02.600">echo</span></p>
          </div></body>
        </tt>"#;
        let parsed = parse_ttml(ttml);
        assert_eq!(parsed.len(), 1);
        assert_eq!(parsed[0].text, "Hello world");
        assert!((parsed[0].start_time - 1.5).abs() < 1e-6);
        assert_eq!(parsed[0].words.len(), 2);
        assert_eq!(parsed[0].background_lines.len(), 1);
    }

    #[test]
    fn parses_standard_lrc() {
        let synced = parse_lrc(
            "t1",
            "[00:12.34] First line\n[00:15.00] Second line",
            "LRCLIB",
        );
        assert_eq!(synced.lines.len(), 2);
        assert_eq!(synced.lines[0].timestamp_ms, 12_340);
        assert_eq!(synced.lines[0].text, "First line");
    }
}

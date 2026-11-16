//! XMLTV parser mirroring `EpgParser.kt`'s observable behavior.

use std::collections::{HashMap, HashSet};
use std::io::BufRead;

use quick_xml::escape::resolve_predefined_entity;
use quick_xml::events::{BytesRef, BytesStart, Event};
use quick_xml::Reader;

use crate::time::parse_time;
use crate::{Channel, Db, Error, Options, Programme};

/// Poll the cancel callback roughly every 4096 events.
struct CancelPoll<'a> {
    cancel: &'a dyn Fn() -> bool,
    ticks: u32,
}

impl<'a> CancelPoll<'a> {
    fn new(cancel: &'a dyn Fn() -> bool) -> Self {
        Self { cancel, ticks: 0 }
    }

    fn tick(&mut self) -> Result<(), Error> {
        self.ticks += 1;
        if self.ticks >= 4096 {
            self.ticks = 0;
            if (self.cancel)() {
                return Err(Error::Cancelled);
            }
        }
        Ok(())
    }
}

struct PendingProgramme {
    channel: String,
    start: i64,
    end: i64,
    title: String,
    desc: Option<String>,
    icon: Option<String>,
    title_preferred: bool,
    desc_preferred: bool,
    /// programme 元素自身的深度：只认它的直接子元素 icon，rating/star-rating 里的徽标不算节目图。
    depth: usize,
}

impl PendingProgramme {
    fn into_programme(self) -> Programme {
        Programme {
            start: self.start,
            end: self.end,
            title: self.title,
            desc: self.desc,
            icon: self.icon,
        }
    }
}

pub(crate) fn parse(bytes: &[u8], opts: &Options, cancel: &dyn Fn() -> bool) -> Result<Db, Error> {
    let bytes = strip_bom(bytes);
    match parse_once(bytes, opts, cancel) {
        // Invalid UTF-8 surfaces as an XML/encoding error from quick-xml.
        // Retry once with U+FFFD replacement, as the Kotlin side never sees raw bytes.
        Err(Error::Xml(_)) => {
            let lossy = String::from_utf8_lossy(bytes);
            parse_once(strip_bom(lossy.as_bytes()), opts, cancel)
        }
        other => other,
    }
}

/// 从任意 `BufRead` 流式解析：不把整份 XML 读进内存，峰值只剩解析结果本身。
pub(crate) fn parse_reader<R: BufRead>(
    reader: R,
    opts: &Options,
    cancel: &dyn Fn() -> bool,
) -> Result<Db, Error> {
    parse_once(reader, opts, cancel)
}

fn strip_bom(bytes: &[u8]) -> &[u8] {
    match bytes {
        [0xEF, 0xBB, 0xBF, rest @ ..] => rest,
        _ => bytes,
    }
}

fn parse_once<R: BufRead>(input: R, opts: &Options, cancel: &dyn Fn() -> bool) -> Result<Db, Error> {
    let mut reader = Reader::from_reader(input);
    reader.config_mut().trim_text(false);

    let preferred_language = opts.preferred_language.to_lowercase();
    let shift_ms = (opts.time_zone_offset_hours as i64).saturating_mul(3_600_000);

    let mut poll = CancelPoll::new(cancel);
    let mut buf = Vec::new();

    let mut channels: Vec<Channel> = Vec::new();
    let mut known_ids: HashSet<String> = HashSet::new();
    let mut programmes: Vec<PendingProgramme> = Vec::new();
    let mut last_channel: Option<Channel> = None;
    let mut last_programme: Option<PendingProgramme> = None;
    // Tracks open elements so truncated documents fail instead of silently succeeding.
    let mut depth: usize = 0;

    loop {
        let event = reader
            .read_event_into(&mut buf)
            .map_err(|e| Error::Xml(e.to_string()))?;
        poll.tick()?;

        match event {
            Event::Start(ref e) => {
                let name = e.name().as_ref().to_string();
                let attrs = attributes(e);
                depth += 1;
                on_start(
                    &name,
                    &attrs,
                    false,
                    &mut reader,
                    &mut buf,
                    &mut poll,
                    &mut depth,
                    opts,
                    &preferred_language,
                    shift_ms,
                    &mut known_ids,
                    &mut last_channel,
                    &mut last_programme,
                )?;
            }
            Event::Empty(ref e) => {
                let name = e.name().as_ref().to_string();
                let attrs = attributes(e);
                on_start(
                    &name,
                    &attrs,
                    true,
                    &mut reader,
                    &mut buf,
                    &mut poll,
                    &mut depth,
                    opts,
                    &preferred_language,
                    shift_ms,
                    &mut known_ids,
                    &mut last_channel,
                    &mut last_programme,
                )?;
                // A self-closing element is also an immediate end tag.
                on_end(
                    &name,
                    &mut last_channel,
                    &mut known_ids,
                    &mut channels,
                    &mut last_programme,
                    &mut programmes,
                );
            }
            Event::End(ref e) => {
                depth = depth.saturating_sub(1);
                let name = e.name().as_ref().to_string();
                on_end(
                    &name,
                    &mut last_channel,
                    &mut known_ids,
                    &mut channels,
                    &mut last_programme,
                    &mut programmes,
                );
            }
            Event::Eof => {
                if depth != 0 {
                    return Err(Error::Xml("unexpected end of document".into()));
                }
                break;
            }
            _ => {}
        }
    }

    Ok(build_db(channels, programmes))
}

#[allow(clippy::too_many_arguments)]
fn on_start<R: BufRead>(
    name: &str,
    attrs: &[(String, String)],
    empty: bool,
    reader: &mut Reader<R>,
    buf: &mut Vec<u8>,
    poll: &mut CancelPoll,
    depth: &mut usize,
    opts: &Options,
    preferred_language: &str,
    shift_ms: i64,
    known_ids: &mut HashSet<String>,
    last_channel: &mut Option<Channel>,
    last_programme: &mut Option<PendingProgramme>,
) -> Result<(), Error> {
    match name {
        "channel" => {
            if let Some(id) = attr(attrs, "id") {
                *last_channel = Some(Channel {
                    id: id.trim().to_string(),
                    names: Vec::new(),
                    logo: None,
                    programmes: std::rc::Rc::from(Vec::new()),
                });
            }
        }
        "display-name" => {
            if last_channel.is_some() {
                let (text, has_text) = if empty {
                    (String::new(), false)
                } else {
                    read_element_text(reader, buf, poll, depth)?
                };
                if has_text {
                    if let Some(channel) = last_channel.as_mut() {
                        channel.names.push(text.trim().to_string());
                    }
                }
            }
        }
        "logo" | "icon" => {
            if let Some(programme) = last_programme.as_mut() {
                // 节目内的 icon 是节目图：只取第一个非空 src，且从不改动频道台标。
                let element_depth = if empty { *depth + 1 } else { *depth };
                if programme.icon.is_none() && element_depth == programme.depth + 1 {
                    if let Some(src) = attr(attrs, "src") {
                        let src = src.trim();
                        if !src.is_empty() {
                            programme.icon = Some(src.to_string());
                        }
                    }
                }
            } else if let Some(src) = attr(attrs, "src") {
                if !src.trim().is_empty() {
                    if let Some(channel) = last_channel.as_mut() {
                        channel.logo = Some(src.to_string());
                    }
                }
            }
        }
        "programme" => {
            let accepted = attr(attrs, "channel")
                .map(|channel| known_ids.contains(channel))
                .unwrap_or(false);
            if accepted {
                let channel = attr(attrs, "channel").unwrap();
                let start = parse_time(attr(attrs, "start"), opts.tz_table).saturating_add(shift_ms);
                let end = parse_time(attr(attrs, "stop"), opts.tz_table);
                let end = if end > 0 { end.saturating_add(shift_ms) } else { end };
                *last_programme = Some(PendingProgramme {
                    channel: channel.trim().to_string(),
                    start,
                    end,
                    title: String::new(),
                    desc: None,
                    icon: None,
                    title_preferred: false,
                    desc_preferred: false,
                    depth: if empty { *depth + 1 } else { *depth },
                });
            }
        }
        "title" => {
            let preferred = is_preferred_lang(attr(attrs, "lang"), preferred_language);
            let text = if empty {
                String::new()
            } else {
                read_element_text(reader, buf, poll, depth)?.0
            };
            if let Some(programme) = last_programme.as_mut() {
                if programme.title.is_empty()
                    || (preferred && !programme.title_preferred)
                {
                    programme.title = text;
                    programme.title_preferred = preferred;
                }
            }
        }
        "desc" => {
            let preferred = is_preferred_lang(attr(attrs, "lang"), preferred_language);
            let text = if empty {
                String::new()
            } else {
                read_element_text(reader, buf, poll, depth)?.0
            };
            if !text.is_empty() && !text.trim().is_empty() {
                if let Some(programme) = last_programme.as_mut() {
                    let replace = programme.desc.is_none()
                        || (preferred && !programme.desc_preferred);
                    if replace {
                        programme.desc = Some(text);
                        programme.desc_preferred = preferred;
                    }
                }
            }
        }
        _ => {}
    }
    Ok(())
}

fn on_end(
    name: &str,
    last_channel: &mut Option<Channel>,
    known_ids: &mut HashSet<String>,
    channels: &mut Vec<Channel>,
    last_programme: &mut Option<PendingProgramme>,
    programmes: &mut Vec<PendingProgramme>,
) {
    match name {
        "channel" => {
            if let Some(channel) = last_channel.take() {
                if !channel.names.is_empty() {
                    known_ids.insert(channel.id.clone());
                    channels.push(channel);
                }
            }
        }
        "programme" => {
            if let Some(programme) = last_programme.take() {
                programmes.push(programme);
            }
        }
        _ => {}
    }
}

/// Read text content until the matching end tag, concatenating any nested content.
///
/// Returns `(text, had_text_node)`; a self-closing element has no text node.
fn read_element_text<R: BufRead>(
    reader: &mut Reader<R>,
    buf: &mut Vec<u8>,
    poll: &mut CancelPoll,
    depth: &mut usize,
) -> Result<(String, bool), Error> {
    let mut text = String::new();
    let mut has_text = false;
    let base = *depth;

    loop {
        let event = reader
            .read_event_into(buf)
            .map_err(|e| Error::Xml(e.to_string()))?;
        poll.tick()?;
        match event {
            Event::Start(_) => *depth += 1,
            Event::Empty(_) => {}
            Event::End(_) => {
                *depth = depth.saturating_sub(1);
                if *depth < base {
                    break;
                }
            }
            Event::Text(ref t) => {
                text.push_str(&t.xml10_content());
                has_text = true;
            }
            Event::CData(ref c) => {
                text.push_str(&c.xml10_content());
                has_text = true;
            }
            Event::GeneralRef(ref r) => {
                text.push_str(&resolve_reference(r));
                has_text = true;
            }
            Event::Eof => return Err(Error::Xml("unexpected end of document".into())),
            _ => {}
        }
    }
    Ok((text, has_text))
}

fn resolve_reference(reference: &BytesRef) -> String {
    if let Ok(Some(ch)) = reference.resolve_char_ref() {
        return ch.to_string();
    }
    let name = reference.xml10_content();
    if reference.is_char_ref() {
        // Invalid numeric reference: keep the raw text rather than failing.
        return format!("&{name};");
    }
    match resolve_predefined_entity(&name) {
        Some(value) => value.to_string(),
        None => format!("&{name};"),
    }
}

fn attributes(element: &BytesStart) -> Vec<(String, String)> {
    let mut out = Vec::new();
    for attribute in element.attributes().with_checks(false) {
        if let Ok(attribute) = attribute {
            let key = attribute.key.as_ref().to_string();
            let value = match attribute.normalized_value(quick_xml::XmlVersion::Implicit1_0) {
                Ok(value) => value.into_owned(),
                Err(_) => attribute.value.to_string(),
            };
            out.push((key, value));
        }
    }
    out
}

fn attr<'a>(attrs: &'a [(String, String)], name: &str) -> Option<&'a str> {
    attrs
        .iter()
        .find(|(key, _)| key == name)
        .map(|(_, value)| value.as_str())
}

fn is_preferred_lang(lang: Option<&str>, preferred_language: &str) -> bool {
    let lang = match lang {
        Some(lang) if !lang.is_empty() => lang,
        _ => return false,
    };
    let normalized = lang.replace('_', "-");
    let primary = normalized.split('-').next().unwrap_or("");
    primary.to_lowercase() == preferred_language
}

fn build_db(channels: Vec<Channel>, programmes: Vec<PendingProgramme>) -> Db {
    let mut grouped: HashMap<String, Vec<Programme>> = HashMap::new();
    for programme in programmes {
        grouped
            .entry(programme.channel.clone())
            .or_default()
            .push(programme.into_programme());
    }

    let mut shared: HashMap<String, std::rc::Rc<[Programme]>> = HashMap::with_capacity(grouped.len());
    let mut total: u64 = 0;
    let channels = channels
        .into_iter()
        .map(|mut channel| {
            // 重复频道 id 共用一份节目：在该 id 第一次出现的频道上排序并按它的台标去掉频道图，
            // 后面同 id 的频道直接复用（各自台标不同时以第一个为准）。
            if let Some(mut list) = grouped.remove(&channel.id) {
                // Stable sort, matching Kotlin's sortedBy.
                list.sort_by_key(|programme| programme.start);
                drop_channel_images(channel.logo.as_deref(), &mut list);
                shared.insert(channel.id.clone(), std::rc::Rc::from(list));
            }
            if let Some(list) = shared.get(&channel.id) {
                total += list.len() as u64;
                channel.programmes = std::rc::Rc::clone(list);
            }
            channel
        })
        .collect();

    Db {
        channels,
        programmes: total.min(u32::MAX as u64) as u32,
    }
}

/// 频道图不算节目图（与 `EpgParser.kt` 的 `dropChannelImages` 同一规则）：
/// 节目图等于频道台标，或该频道至少两个带图节目且全是同一张图（如 now TV 每个节目都挂频道图）时置空。
fn drop_channel_images(logo: Option<&str>, programmes: &mut [Programme]) {
    let logo = logo.map(str::trim);
    let mut with_icon = 0usize;
    let mut first: Option<&str> = None;
    let mut single = true;
    for icon in programmes.iter().filter_map(|programme| programme.icon.as_deref()) {
        with_icon += 1;
        match first {
            None => first = Some(icon),
            Some(seen) if seen != icon => single = false,
            Some(_) => {}
        }
    }
    if with_icon == 0 {
        return;
    }
    let all_same = with_icon >= 2 && single;
    for programme in programmes.iter_mut() {
        if all_same || programme.icon.as_deref() == logo {
            programme.icon = None;
        }
    }
}

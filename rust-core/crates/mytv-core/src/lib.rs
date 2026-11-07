//! Pure-Rust XMLTV parsing and `.epgb` writing for the myTV Android app.
//!
//! This crate has no JNI / Android dependencies so it can be tested on the host.

mod epgb;
mod parser;
mod time;

use std::fmt;
use std::fs::File;
use std::io::{BufRead, BufReader, Read};
use std::path::Path;

/// Parsing / IO failures.
#[derive(Debug)]
pub enum Error {
    Io(std::io::Error),
    Xml(String),
    Invalid(String),
    Cancelled,
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Error::Io(e) => write!(f, "io error: {e}"),
            Error::Xml(s) => write!(f, "xml error: {s}"),
            Error::Invalid(s) => write!(f, "invalid data: {s}"),
            Error::Cancelled => write!(f, "cancelled"),
        }
    }
}

impl std::error::Error for Error {}

/// A parsed EPG database.
#[derive(Debug, Clone)]
pub struct Db {
    pub channels: Vec<Channel>,
    /// Total number of programme records (duplicate channel ids each count).
    pub programmes: u32,
}

#[derive(Debug, Clone)]
pub struct Channel {
    pub id: String,
    pub names: Vec<String>,
    pub logo: Option<String>,
    pub programmes: Vec<Programme>,
}

#[derive(Debug, Clone)]
pub struct Programme {
    pub start: i64,
    pub end: i64,
    pub title: String,
    pub desc: Option<String>,
}

/// Parse options supplied by the Kotlin side.
pub struct Options<'a> {
    /// Ascending pairs `[segment_start_millis, utc_offset_millis, ...]`.
    pub tz_table: &'a [i64],
    /// App (or system) language, e.g. `zh`. Compared case-insensitively.
    pub preferred_language: &'a str,
    /// Source-level shift applied to every programme start (only positive ends get it too).
    pub time_zone_offset_hours: i32,
}

/// Parse XMLTV bytes. Never panics on malformed input.
pub fn parse_xmltv(
    bytes: &[u8],
    opts: &Options,
    cancel: &dyn Fn() -> bool,
) -> Result<Db, Error> {
    parser::parse(bytes, opts, cancel)
}

/// Read an XMLTV file, parse it, and write the `.epgb` binary cache.
///
/// Returns `(channel_count, programme_count)`.
pub fn xmltv_to_epgb(
    xml: &Path,
    out: &Path,
    opts: &Options,
    cancel: &dyn Fn() -> bool,
) -> Result<(u32, u32), Error> {
    let db = parse_file(xml, opts, cancel)?;
    write_epgb(&db, out, cancel)
}

/// 流式读取并解析：正常输入全程只占 BufReader 的缓冲区，不再整份读入。
/// 只有 quick-xml 报编码错误时，才整份重读一次并按 U+FFFD 替换后重试。
fn parse_file(path: &Path, opts: &Options, cancel: &dyn Fn() -> bool) -> Result<Db, Error> {
    let mut reader = open_stripped(path)?;
    match parser::parse_reader(&mut reader, opts, cancel) {
        Ok(db) => Ok(db),
        Err(Error::Xml(_)) => {
            let mut bytes = Vec::new();
            let file = File::open(path).map_err(Error::Io)?;
            BufReader::new(file)
                .read_to_end(&mut bytes)
                .map_err(Error::Io)?;
            parse_xmltv(&bytes, opts, cancel)
        }
        Err(err) => Err(err),
    }
}

fn open_stripped(path: &Path) -> Result<BufReader<File>, Error> {
    let file = File::open(path).map_err(Error::Io)?;
    let mut reader = BufReader::new(file);
    let has_bom = {
        let buffer = reader.fill_buf().map_err(Error::Io)?;
        buffer.starts_with(&[0xEF, 0xBB, 0xBF])
    };
    if has_bom {
        reader.consume(3);
    }
    Ok(reader)
}

/// Write a `.epgb` v1 file. Returns `(channel_count, programme_count)`.
pub fn write_epgb(db: &Db, out: &Path, cancel: &dyn Fn() -> bool) -> Result<(u32, u32), Error> {
    let (bytes, channels, programmes) = epgb::encode(db, cancel)?;
    {
        use std::io::Write;
        let file = std::fs::File::create(out).map_err(Error::Io)?;
        let mut writer = std::io::BufWriter::new(file);
        writer.write_all(&bytes).map_err(Error::Io)?;
        writer.flush().map_err(Error::Io)?;
    }
    Ok((channels, programmes))
}

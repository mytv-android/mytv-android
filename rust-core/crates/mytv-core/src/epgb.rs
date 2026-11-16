//! `.epgb` v2 writer (little-endian).
//!
//! v2：节目记录 28 字节 = start i64、end i64、title u32、desc u32、icon u32（无则 0xFFFFFFFF）。
//!
//! 直接流式写入文件：不构造整份输出缓冲，也不复制字符串池，
//! 峰值只剩解析结果本身。

use std::collections::HashMap;
use std::fs::OpenOptions;
use std::io::{BufWriter, Seek, SeekFrom, Write};

use xxhash_rust::xxh64::Xxh64;

use crate::{Db, Error};

const MAGIC: &[u8; 8] = b"MYTVEPG\0";
const VERSION: u32 = 2;
const NONE_STRING: u32 = 0xFFFF_FFFF;
const HEADER_SIZE: u64 = 72;
const CHANNEL_SIZE: u64 = 24;
const PROGRAMME_SIZE: u64 = 28;
const NAME_REF_SIZE: u64 = 4;
const HASH_OFFSET: u64 = 64;

/// 字符串池借用 Db 里的字符串，不复制。
struct Interner<'a> {
    map: HashMap<&'a str, u32>,
    strings: Vec<&'a str>,
}

impl<'a> Interner<'a> {
    fn new() -> Self {
        Self {
            map: HashMap::new(),
            strings: Vec::new(),
        }
    }

    fn intern(&mut self, value: &'a str) -> Result<u32, Error> {
        if let Some(&index) = self.map.get(value) {
            return Ok(index);
        }
        let index = to_u32(self.strings.len(), "string count")?;
        self.map.insert(value, index);
        self.strings.push(value);
        Ok(index)
    }
}

struct EncChannel {
    id: u32,
    logo: u32,
    name_start: u32,
    name_count: u32,
    prog_start: u32,
    prog_count: u32,
}

/// 边写边算 payload 的 xxh64。
struct HashingWriter<W: Write> {
    inner: W,
    hasher: Xxh64,
}

impl<W: Write> HashingWriter<W> {
    fn new(inner: W) -> Self {
        Self {
            inner,
            hasher: Xxh64::new(0),
        }
    }
}

impl<W: Write> Write for HashingWriter<W> {
    fn write(&mut self, buf: &[u8]) -> std::io::Result<usize> {
        let written = self.inner.write(buf)?;
        self.hasher.update(&buf[..written]);
        Ok(written)
    }

    fn flush(&mut self) -> std::io::Result<()> {
        self.inner.flush()
    }
}

pub(crate) fn write(
    db: &Db,
    out: &std::path::Path,
    cancel: &dyn Fn() -> bool,
) -> Result<(u32, u32), Error> {
    let mut interner = Interner::new();
    let mut ticker: u32 = 0;

    let mut enc_channels: Vec<EncChannel> = Vec::with_capacity(db.channels.len());
    let mut name_refs: Vec<u32> = Vec::new();
    let mut programme_total: u64 = 0;

    for channel in &db.channels {
        let id = interner.intern(&channel.id)?;
        let logo = match &channel.logo {
            Some(logo) => interner.intern(logo)?,
            None => NONE_STRING,
        };
        let name_start = to_u32(name_refs.len(), "name ref count")?;
        for name in channel.names.iter() {
            name_refs.push(interner.intern(name)?);
        }
        let name_count = to_u32(channel.names.len(), "name count")?;
        programme_total += channel.programmes.len() as u64;
        enc_channels.push(EncChannel {
            id,
            logo,
            name_start,
            name_count,
            prog_start: 0,
            prog_count: 0,
        });
    }

    // 先登记全部标题/简介/节目图的字符串索引，再回头算每频道的节目段起点。
    for (index, channel) in db.channels.iter().enumerate() {
        for programme in channel.programmes.iter() {
            ticker += 1;
            if ticker >= 4096 {
                ticker = 0;
                if cancel() {
                    return Err(Error::Cancelled);
                }
            }
            interner.intern(&programme.title)?;
            if let Some(desc) = &programme.desc {
                interner.intern(desc)?;
            }
            if let Some(icon) = &programme.icon {
                interner.intern(icon)?;
            }
        }
        enc_channels[index].prog_count = to_u32(channel.programmes.len(), "programme count")?;
    }
    let mut running: u64 = 0;
    for enc in &mut enc_channels {
        enc.prog_start = to_u32(running as usize, "programme count")?;
        running += enc.prog_count as u64;
    }
    if running != programme_total {
        return Err(Error::Invalid("programme count mismatch".into()));
    }

    let channel_count = to_u32(enc_channels.len(), "channel count")?;
    let programme_count = to_u32(programme_total as usize, "programme count")?;
    let name_ref_count = to_u32(name_refs.len(), "name ref count")?;
    let string_count = to_u32(interner.strings.len(), "string count")?;

    let channel_offset = HEADER_SIZE;
    let name_ref_offset = channel_offset + CHANNEL_SIZE * channel_count as u64;
    let programme_offset = name_ref_offset + NAME_REF_SIZE * name_ref_count as u64;
    let string_offset = programme_offset + PROGRAMME_SIZE * programme_count as u64;

    let mut string_offsets: Vec<u32> = Vec::with_capacity(interner.strings.len() + 1);
    let mut string_bytes: u64 = 0;
    for value in &interner.strings {
        string_offsets.push(to_u32(string_bytes as usize, "string data size")?);
        string_bytes += value.len() as u64;
    }
    string_offsets.push(to_u32(string_bytes as usize, "string data size")?);

    let file = OpenOptions::new()
        .read(true)
        .write(true)
        .create(true)
        .truncate(true)
        .open(out)
        .map_err(Error::Io)?;
    let mut buffered = BufWriter::new(file);

    let mut header = Vec::with_capacity(HEADER_SIZE as usize);
    header.extend_from_slice(MAGIC);
    push_u32(&mut header, VERSION);
    push_u32(&mut header, channel_count);
    push_u32(&mut header, programme_count);
    push_u32(&mut header, name_ref_count);
    push_u32(&mut header, string_count);
    push_u32(&mut header, 0);
    push_u64(&mut header, channel_offset);
    push_u64(&mut header, name_ref_offset);
    push_u64(&mut header, programme_offset);
    push_u64(&mut header, string_offset);
    push_u64(&mut header, 0); // payload hash placeholder
    debug_assert_eq!(header.len() as u64, HEADER_SIZE);
    // 头部不参与 payload 哈希，先直接写出，再把后续写入套上哈希器。
    buffered.write_all(&header).map_err(Error::Io)?;
    let mut writer = HashingWriter::new(buffered);

    for channel in &enc_channels {
        let mut record = Vec::with_capacity(CHANNEL_SIZE as usize);
        push_u32(&mut record, channel.id);
        push_u32(&mut record, channel.logo);
        push_u32(&mut record, channel.name_start);
        push_u32(&mut record, channel.name_count);
        push_u32(&mut record, channel.prog_start);
        push_u32(&mut record, channel.prog_count);
        writer.write_all(&record).map_err(Error::Io)?;
    }

    for name_ref in &name_refs {
        writer
            .write_all(&name_ref.to_le_bytes())
            .map_err(Error::Io)?;
    }

    for channel in db.channels.iter() {
        for programme in channel.programmes.iter() {
            ticker += 1;
            if ticker >= 4096 {
                ticker = 0;
                if cancel() {
                    return Err(Error::Cancelled);
                }
            }
            let title = interner.map[programme.title.as_str()];
            let desc = match &programme.desc {
                Some(desc) => interner.map[desc.as_str()],
                None => NONE_STRING,
            };
            let icon = match &programme.icon {
                Some(icon) => interner.map[icon.as_str()],
                None => NONE_STRING,
            };
            let mut record = [0u8; PROGRAMME_SIZE as usize];
            record[0..8].copy_from_slice(&programme.start.to_le_bytes());
            record[8..16].copy_from_slice(&programme.end.to_le_bytes());
            record[16..20].copy_from_slice(&title.to_le_bytes());
            record[20..24].copy_from_slice(&desc.to_le_bytes());
            record[24..28].copy_from_slice(&icon.to_le_bytes());
            writer.write_all(&record).map_err(Error::Io)?;
        }
    }

    writer
        .write_all(&string_count.to_le_bytes())
        .map_err(Error::Io)?;
    for offset in &string_offsets {
        writer.write_all(&offset.to_le_bytes()).map_err(Error::Io)?;
    }
    for value in &interner.strings {
        writer.write_all(value.as_bytes()).map_err(Error::Io)?;
    }

    let hash = writer.hasher.digest();
    let mut inner = writer.inner;
    inner.flush().map_err(Error::Io)?;
    inner
        .seek(SeekFrom::Start(HASH_OFFSET))
        .map_err(Error::Io)?;
    inner.write_all(&hash.to_le_bytes()).map_err(Error::Io)?;
    inner.flush().map_err(Error::Io)?;

    Ok((channel_count, programme_count))
}

fn to_u32(value: usize, what: &str) -> Result<u32, Error> {
    u32::try_from(value).map_err(|_| Error::Invalid(format!("{what} exceeds u32")))
}

fn push_u32(out: &mut Vec<u8>, value: u32) {
    out.extend_from_slice(&value.to_le_bytes());
}

fn push_u64(out: &mut Vec<u8>, value: u64) {
    out.extend_from_slice(&value.to_le_bytes());
}

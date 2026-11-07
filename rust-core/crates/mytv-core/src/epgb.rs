//! `.epgb` v1 writer (little-endian).

use std::collections::HashMap;
use std::rc::Rc;

use xxhash_rust::xxh64::xxh64;

use crate::{Db, Error};

const MAGIC: &[u8; 8] = b"MYTVEPG\0";
const VERSION: u32 = 1;
const NONE_STRING: u32 = 0xFFFF_FFFF;
const HEADER_SIZE: u64 = 72;
const CHANNEL_SIZE: u64 = 24;
const PROGRAMME_SIZE: u64 = 24;
const NAME_REF_SIZE: u64 = 4;

struct Interner {
    map: HashMap<Rc<str>, u32>,
    strings: Vec<Rc<str>>,
}

impl Interner {
    fn new() -> Self {
        Self {
            map: HashMap::new(),
            strings: Vec::new(),
        }
    }

    fn intern(&mut self, value: &str) -> Result<u32, Error> {
        if let Some(&index) = self.map.get(value) {
            return Ok(index);
        }
        let index = to_u32(self.strings.len(), "string count")?;
        let owned: Rc<str> = Rc::from(value);
        self.map.insert(owned.clone(), index);
        self.strings.push(owned);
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

struct EncProgramme {
    start: i64,
    end: i64,
    title: u32,
    desc: u32,
}

pub(crate) fn encode(
    db: &Db,
    cancel: &dyn Fn() -> bool,
) -> Result<(Vec<u8>, u32, u32), Error> {
    let mut interner = Interner::new();
    let mut ticker: u32 = 0;

    let mut enc_channels: Vec<EncChannel> = Vec::with_capacity(db.channels.len());
    let mut name_refs: Vec<u32> = Vec::new();

    for channel in &db.channels {
        let id = interner.intern(&channel.id)?;
        let logo = match &channel.logo {
            Some(logo) => interner.intern(logo)?,
            None => NONE_STRING,
        };
        let name_start = to_u32(name_refs.len(), "name ref count")?;
        for name in &channel.names {
            name_refs.push(interner.intern(name)?);
        }
        let name_count = to_u32(channel.names.len(), "name count")?;
        enc_channels.push(EncChannel {
            id,
            logo,
            name_start,
            name_count,
            prog_start: 0,
            prog_count: 0,
        });
    }

    let mut enc_programmes: Vec<EncProgramme> = Vec::new();
    for (index, channel) in db.channels.iter().enumerate() {
        enc_channels[index].prog_start = to_u32(enc_programmes.len(), "programme count")?;
        for programme in &channel.programmes {
            ticker += 1;
            if ticker >= 4096 {
                ticker = 0;
                if cancel() {
                    return Err(Error::Cancelled);
                }
            }
            let title = interner.intern(&programme.title)?;
            let desc = match &programme.desc {
                Some(desc) => interner.intern(desc)?,
                None => NONE_STRING,
            };
            enc_programmes.push(EncProgramme {
                start: programme.start,
                end: programme.end,
                title,
                desc,
            });
        }
        enc_channels[index].prog_count = enc_channels[index]
            .prog_count
            .checked_add(to_u32(channel.programmes.len(), "programme count")?)
            .ok_or_else(|| Error::Invalid("programme count overflow".into()))?;
    }

    let channel_count = to_u32(enc_channels.len(), "channel count")?;
    let programme_count = to_u32(enc_programmes.len(), "programme count")?;
    let name_ref_count = to_u32(name_refs.len(), "name ref count")?;
    let string_count = to_u32(interner.strings.len(), "string count")?;

    let channel_offset = HEADER_SIZE;
    let name_ref_offset = channel_offset + CHANNEL_SIZE * channel_count as u64;
    let programme_offset = name_ref_offset + NAME_REF_SIZE * name_ref_count as u64;
    let string_offset = programme_offset + PROGRAMME_SIZE * programme_count as u64;

    let mut string_data: Vec<u8> = Vec::new();
    let mut string_offsets: Vec<u32> = Vec::with_capacity(interner.strings.len() + 1);
    for value in &interner.strings {
        string_offsets.push(to_u32(string_data.len(), "string data size")?);
        string_data.extend_from_slice(value.as_bytes());
    }
    string_offsets.push(to_u32(string_data.len(), "string data size")?);

    let mut out: Vec<u8> = Vec::with_capacity(string_offset as usize + string_data.len() + 4096);
    out.extend_from_slice(MAGIC);
    push_u32(&mut out, VERSION);
    push_u32(&mut out, channel_count);
    push_u32(&mut out, programme_count);
    push_u32(&mut out, name_ref_count);
    push_u32(&mut out, string_count);
    push_u32(&mut out, 0);
    push_u64(&mut out, channel_offset);
    push_u64(&mut out, name_ref_offset);
    push_u64(&mut out, programme_offset);
    push_u64(&mut out, string_offset);
    push_u64(&mut out, 0); // payload hash placeholder
    debug_assert_eq!(out.len() as u64, HEADER_SIZE);

    for channel in &enc_channels {
        push_u32(&mut out, channel.id);
        push_u32(&mut out, channel.logo);
        push_u32(&mut out, channel.name_start);
        push_u32(&mut out, channel.name_count);
        push_u32(&mut out, channel.prog_start);
        push_u32(&mut out, channel.prog_count);
    }
    for name_ref in &name_refs {
        push_u32(&mut out, *name_ref);
    }
    for programme in &enc_programmes {
        push_i64(&mut out, programme.start);
        push_i64(&mut out, programme.end);
        push_u32(&mut out, programme.title);
        push_u32(&mut out, programme.desc);
    }
    push_u32(&mut out, string_count);
    for offset in &string_offsets {
        push_u32(&mut out, *offset);
    }
    out.extend_from_slice(&string_data);

    debug_assert_eq!(out.len() as u64, string_offset + string_data.len() as u64 + 4 + 4 * (string_count as u64 + 1));

    let hash = xxh64(&out[HEADER_SIZE as usize..], 0);
    out[64..72].copy_from_slice(&hash.to_le_bytes());

    Ok((out, channel_count, programme_count))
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

fn push_i64(out: &mut Vec<u8>, value: i64) {
    out.extend_from_slice(&value.to_le_bytes());
}

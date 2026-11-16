use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU32, Ordering};

use mytv_core::{parse_xmltv, write_epgb, xmltv_to_epgb, Options};
use xxhash_rust::xxh64::xxh64;

static COUNTER: AtomicU32 = AtomicU32::new(0);

fn fixture(name: &str) -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("../../fixtures")
        .join(name)
}

fn temp_path(extension: &str) -> PathBuf {
    let id = COUNTER.fetch_add(1, Ordering::SeqCst);
    std::env::temp_dir().join(format!("mytv-core-test-{}-{id}.{extension}", std::process::id()))
}

fn options() -> Options<'static> {
    Options {
        tz_table: &[],
        preferred_language: "zh",
        time_zone_offset_hours: 0,
    }
}

fn u32_at(data: &[u8], offset: usize) -> u32 {
    u32::from_le_bytes(data[offset..offset + 4].try_into().unwrap())
}

fn u64_at(data: &[u8], offset: usize) -> u64 {
    u64::from_le_bytes(data[offset..offset + 8].try_into().unwrap())
}

fn i64_at(data: &[u8], offset: usize) -> i64 {
    i64::from_le_bytes(data[offset..offset + 8].try_into().unwrap())
}

#[test]
fn epgb_round_trip() {
    let xml = std::fs::read(fixture("duplicate-ids.xml")).unwrap();
    let db = parse_xmltv(&xml, &options(), &|| false).unwrap();
    let out = temp_path("epgb");
    write_epgb(&db, &out, &|| false).unwrap();
    let data = std::fs::read(&out).unwrap();
    std::fs::remove_file(&out).ok();

    assert_eq!(&data[0..8], b"MYTVEPG\0");
    assert_eq!(u32_at(&data, 8), 2);
    let channel_count = u32_at(&data, 12) as usize;
    let programme_count = u32_at(&data, 16) as usize;
    let name_ref_count = u32_at(&data, 20) as usize;
    let string_count = u32_at(&data, 24) as usize;
    assert_eq!(u32_at(&data, 28), 0);
    assert_eq!(channel_count, 3);
    assert_eq!(programme_count as u32, db.programmes);
    assert_eq!(name_ref_count, 3);

    let channel_offset = u64_at(&data, 32) as usize;
    let name_ref_offset = u64_at(&data, 40) as usize;
    let programme_offset = u64_at(&data, 48) as usize;
    let string_offset = u64_at(&data, 56) as usize;
    assert_eq!(channel_offset, 72);
    assert_eq!(name_ref_offset, 72 + 24 * channel_count);
    assert_eq!(programme_offset, name_ref_offset + 4 * name_ref_count);
    assert_eq!(
        string_offset,
        programme_offset + 28 * programme_count
    );

    // Payload hash covers everything after the header.
    assert_eq!(u64_at(&data, 64), xxh64(&data[72..], 0));

    // String section layout.
    assert_eq!(u32_at(&data, string_offset), string_count as u32);
    let offset_table = string_offset + 4;
    let data_start = offset_table + 4 * (string_count + 1);
    let last = u32_at(&data, offset_table + 4 * string_count) as usize;
    assert_eq!(data_start + last, data.len());

    let string_at = |index: u32| -> &str {
        let start = u32_at(&data, offset_table + 4 * index as usize) as usize;
        let end = u32_at(&data, offset_table + 4 * (index as usize + 1)) as usize;
        std::str::from_utf8(&data[data_start + start..data_start + end]).unwrap()
    };

    // Channels.
    struct ChannelView {
        id: u32,
        logo: u32,
        name_start: u32,
        name_count: u32,
        prog_start: u32,
        prog_count: u32,
    }
    let channels: Vec<ChannelView> = (0..channel_count)
        .map(|i| {
            let base = channel_offset + 24 * i;
            ChannelView {
                id: u32_at(&data, base),
                logo: u32_at(&data, base + 4),
                name_start: u32_at(&data, base + 8),
                name_count: u32_at(&data, base + 12),
                prog_start: u32_at(&data, base + 16),
                prog_count: u32_at(&data, base + 20),
            }
        })
        .collect();

    assert_eq!(string_at(channels[0].id), "dup");
    assert_eq!(string_at(channels[1].id), "dup");
    assert_eq!(channels[0].logo, u32::MAX);
    assert_eq!(string_at(channels[2].id), "other");

    for channel in &channels {
        for n in 0..channel.name_count {
            let index = u32_at(&data, name_ref_offset + 4 * (channel.name_start + n) as usize);
            assert!(index < string_count as u32);
        }
        assert!(
            channel.prog_start as usize + channel.prog_count as usize <= programme_count
        );
    }

    // Duplicate id channels share programme records (same title string indices).
    let programme_indices = |channel: &ChannelView| -> Vec<u32> {
        (0..channel.prog_count)
            .map(|i| channel.prog_start + i)
            .collect()
    };
    let titles = |channel: &ChannelView| -> Vec<u32> {
        programme_indices(channel)
            .into_iter()
            .map(|index| {
                u32_at(&data, programme_offset + 28 * index as usize + 16)
            })
            .collect()
    };
    assert_eq!(titles(&channels[0]), titles(&channels[1]));
    let t0 = titles(&channels[0]);
    assert_eq!(string_at(t0[0]), "First programme");
    assert_eq!(string_at(t0[1]), "Second programme");
    assert_eq!(channels[2].prog_count, 1);

    // Programme ordering by start within a channel.
    let indices = programme_indices(&channels[0]);
    let start = |index: u32| i64_at(&data, programme_offset + 28 * index as usize);
    assert!(start(indices[0]) < start(indices[1]));

    // Empty desc uses the sentinel.
    let desc0 = u32_at(&data, programme_offset + 28 * indices[0] as usize + 20);
    assert_eq!(desc0, u32::MAX);
    // No programme icon uses the sentinel too.
    let icon0 = u32_at(&data, programme_offset + 28 * indices[0] as usize + 24);
    assert_eq!(icon0, u32::MAX);
}

#[test]
fn epgb_programme_icons() {
    let xml = r#"<tv>
        <channel id="c"><display-name>C</display-name><icon src="logo.png"/></channel>
        <programme channel="c" start="20240101000000"><title>A</title><icon src="still-a.jpg"/></programme>
        <programme channel="c" start="20240101010000"><title>B</title></programme>
        <programme channel="c" start="20240101020000"><title>A</title><icon src="still-a.jpg"/></programme>
        <programme channel="c" start="20240101030000"><title>D</title><icon src="still-d.jpg"/></programme>
    </tv>"#;
    let db = parse_xmltv(xml.as_bytes(), &options(), &|| false).unwrap();
    let out = temp_path("epgb");
    write_epgb(&db, &out, &|| false).unwrap();
    let data = std::fs::read(&out).unwrap();
    std::fs::remove_file(&out).ok();

    let programme_count = u32_at(&data, 16) as usize;
    let string_count = u32_at(&data, 24) as usize;
    let programme_offset = u64_at(&data, 48) as usize;
    let string_offset = u64_at(&data, 56) as usize;
    assert_eq!(programme_count, 4);
    assert_eq!(string_offset, programme_offset + 28 * programme_count);
    // "c", "logo.png", "C", "A", "still-a.jpg", "B", "D", "still-d.jpg": repeated icon URLs share one string.
    assert_eq!(string_count, 8);

    let offset_table = string_offset + 4;
    let data_start = offset_table + 4 * (string_count + 1);
    let string_at = |index: u32| -> &str {
        let start = u32_at(&data, offset_table + 4 * index as usize) as usize;
        let end = u32_at(&data, offset_table + 4 * (index as usize + 1)) as usize;
        std::str::from_utf8(&data[data_start + start..data_start + end]).unwrap()
    };
    let icon = |p: usize| u32_at(&data, programme_offset + 28 * p + 24);
    assert_eq!(string_at(icon(0)), "still-a.jpg");
    assert_eq!(icon(1), u32::MAX);
    assert_eq!(icon(2), icon(0));
    assert_eq!(string_at(icon(3)), "still-d.jpg");
}

#[test]
fn epgb_strings_are_deduplicated() {
    let xml = r#"<tv>
        <channel id="c"><display-name>Name</display-name><display-name>Name</display-name></channel>
        <programme channel="c" start="20240101000000"><title>Repeat</title></programme>
        <programme channel="c" start="20240101010000"><title>Repeat</title></programme>
        <programme channel="c" start="20240101020000"><title>Unique</title></programme>
    </tv>"#;
    let db = parse_xmltv(xml.as_bytes(), &options(), &|| false).unwrap();
    let out = temp_path("epgb");
    write_epgb(&db, &out, &|| false).unwrap();
    let data = std::fs::read(&out).unwrap();
    std::fs::remove_file(&out).ok();

    let string_count = u32_at(&data, 24);
    // "c", "Name", "Repeat", "Unique".
    assert_eq!(string_count, 4);
}

#[test]
fn xmltv_to_epgb_reads_and_writes_files() {
    let out = temp_path("epgb");
    let (channels, programmes) =
        xmltv_to_epgb(&fixture("basic.xml"), &out, &options(), &|| false).unwrap();
    assert_eq!(channels, 2);
    assert_eq!(programmes, 3);
    let data = std::fs::read(&out).unwrap();
    std::fs::remove_file(&out).ok();
    assert_eq!(u32_at(&data, 12), channels);
    assert_eq!(u32_at(&data, 16), programmes);
}

#[test]
fn xmltv_to_epgb_cancels() {
    let xml_path = temp_path("xml");
    let out = temp_path("epgb");
    let mut xml = String::from("<tv>");
    for _ in 0..5000 {
        xml.push_str("<x/>");
    }
    xml.push_str("</tv>");
    std::fs::write(&xml_path, xml).unwrap();

    let error = xmltv_to_epgb(&xml_path, &out, &options(), &|| true).unwrap_err();
    assert!(matches!(error, mytv_core::Error::Cancelled), "got {error:?}");
    std::fs::remove_file(&xml_path).ok();
    std::fs::remove_file(&out).ok();
}

#[test]
fn empty_db_writes_valid_file() {
    let db = parse_xmltv(b"<tv></tv>", &options(), &|| false).unwrap();
    let out = temp_path("epgb");
    write_epgb(&db, &out, &|| false).unwrap();
    let data = std::fs::read(&out).unwrap();
    std::fs::remove_file(&out).ok();
    assert_eq!(data.len(), 72 + 4 + 4);
    assert_eq!(u64_at(&data, 56), 72);
    assert_eq!(u32_at(&data, 24), 0);
    assert_eq!(u64_at(&data, 64), xxh64(&data[72..], 0));
}

#[test]
fn parse_helper_path_is_stable() {
    // Guards against accidental fixture moves.
    assert!(Path::new(&fixture("basic.xml")).exists());
}

#[test]
fn invalid_utf8_file_falls_back_to_lossy_streaming() {
    let xml_path = temp_path("xml");
    let out = temp_path("epgb");
    let mut xml = b"<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv><channel id=\"c\"><display-name>C</display-name></channel>\
        <programme channel=\"c\" start=\"20240101120000\" stop=\"20240101130000\"><title>A"
        .to_vec();
    xml.push(0xFF);
    xml.extend_from_slice(b"B</title></programme></tv>");
    std::fs::write(&xml_path, &xml).unwrap();

    let (channels, programmes) = xmltv_to_epgb(&xml_path, &out, &options(), &|| false).unwrap();
    assert_eq!((channels, programmes), (1, 1));

    let data = std::fs::read(&out).unwrap();
    std::fs::remove_file(&xml_path).ok();
    std::fs::remove_file(&out).ok();

    let string_count = u32_at(&data, 24);
    let string_offset = u64_at(&data, 56) as usize;
    let offset_table = string_offset + 4;
    let data_start = offset_table + 4 * (string_count as usize + 1);
    let strings: Vec<&str> = (0..string_count as usize)
        .map(|i| {
            let start = u32_at(&data, offset_table + 4 * i) as usize;
            let end = u32_at(&data, offset_table + 4 * (i + 1)) as usize;
            std::str::from_utf8(&data[data_start + start..data_start + end]).unwrap()
        })
        .collect();
    assert!(
        strings.iter().any(|value| value.contains('\u{FFFD}')),
        "lossy replacement missing: {strings:?}"
    );
}

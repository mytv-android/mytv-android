use std::path::PathBuf;

use mytv_core::{parse_xmltv, Db, Error, Options};

fn fixture(name: &str) -> String {
    let path = PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("../../fixtures")
        .join(name);
    std::fs::read_to_string(path).unwrap()
}

fn options<'a>(tz: &'a [i64], language: &'a str) -> Options<'a> {
    Options {
        tz_table: tz,
        preferred_language: language,
        time_zone_offset_hours: 0,
    }
}

fn parse(xml: &str) -> Db {
    parse_xmltv(xml.as_bytes(), &options(&[], "zh"), &|| false).unwrap()
}

fn parse_err(xml: &str) -> Error {
    parse_xmltv(xml.as_bytes(), &options(&[], "zh"), &|| false).unwrap_err()
}

#[test]
fn basic_channels_and_programmes() {
    let db = parse(&fixture("basic.xml"));
    assert_eq!(db.channels.len(), 2);
    assert_eq!(db.programmes, 3);

    let cctv1 = &db.channels[0];
    assert_eq!(cctv1.id, "cctv1");
    assert_eq!(cctv1.names, vec!["CCTV-1".to_string(), String::new()]);
    assert_eq!(cctv1.logo.as_deref(), Some("http://logo/one2.png"));
    assert_eq!(cctv1.programmes.len(), 2);

    let first = &cctv1.programmes[0];
    assert_eq!(first.title, "Earlier & First");
    assert_eq!(first.desc.as_deref(), Some("CDATA <text>"));
    assert_eq!(first.start, 1_704_074_400_000);
    assert_eq!(first.end, 1_704_078_000_000);

    let second = &cctv1.programmes[1];
    assert_eq!(second.title, "早间新闻");
    assert_eq!(second.desc.as_deref(), Some("中文简介"));

    let cctv2 = &db.channels[1];
    assert_eq!(cctv2.id, "cctv2");
    assert_eq!(cctv2.logo.as_deref(), Some("http://logo/two.png"));
    assert_eq!(cctv2.programmes[0].title, "A & B 中");
}

#[test]
fn language_preferences() {
    let db = parse(&fixture("languages.xml"));
    assert_eq!(db.channels.len(), 1);
    let programmes = &db.channels[0].programmes;
    assert_eq!(programmes.len(), 5);

    // No preferred title available: first title wins.
    assert_eq!(programmes[0].title, "English only");
    assert_eq!(programmes[0].desc.as_deref(), Some("D-en"));

    // zh-CN / zh_CN both match preferred zh.
    assert_eq!(programmes[1].title, "简体");
    assert_eq!(programmes[1].desc.as_deref(), Some("中文简介"));

    // zh-Hans and uppercase ZH both match.
    assert_eq!(programmes[2].title, "简体二");
    assert_eq!(programmes[2].desc.as_deref(), Some("大写语言"));

    // Non-preferred later title does not override; blank desc is ignored.
    assert_eq!(programmes[3].title, "NoLang");
    assert_eq!(programmes[3].desc.as_deref(), Some("Real description"));

    // Whitespace-only title is preserved raw; blank desc is dropped.
    assert_eq!(programmes[4].title, "   ");
    assert!(programmes[4].desc.is_none());
}

#[test]
fn channel_without_display_name_is_dropped() {
    let xml = r#"<tv>
        <channel id="a"></channel>
        <channel id="b"><display-name/></channel>
        <channel id="c"><display-name>Kept</display-name></channel>
    </tv>"#;
    let db = parse(xml);
    assert_eq!(db.channels.len(), 1);
    assert_eq!(db.channels[0].id, "c");
    // Self-closing display-name has no text node: no empty name is appended.
    assert_eq!(db.channels[0].names, vec!["Kept".to_string()]);
}

#[test]
fn programme_ordering_and_filtering() {
    let db = parse(&fixture("ordering.xml"));
    assert_eq!(db.channels.len(), 1);
    let channel = &db.channels[0];
    assert_eq!(channel.id, "late");
    assert_eq!(channel.programmes.len(), 3);
    // Stable sort by start.
    assert_eq!(channel.programmes[0].title, "first A");
    assert_eq!(channel.programmes[1].title, "first B");
    assert_eq!(channel.programmes[2].title, "third start");
    assert_eq!(db.programmes, 3);
}

#[test]
fn duplicate_channel_ids_share_programmes() {
    let db = parse(&fixture("duplicate-ids.xml"));
    assert_eq!(db.channels.len(), 3);
    assert_eq!(db.channels[0].id, "dup");
    assert_eq!(db.channels[1].id, "dup");
    assert_eq!(db.channels[0].names, vec!["First".to_string()]);
    assert_eq!(db.channels[1].names, vec!["Second".to_string()]);
    assert_eq!(db.channels[0].programmes.len(), 2);
    assert_eq!(db.channels[1].programmes.len(), 2);
    assert_eq!(db.channels[0].programmes[0].title, "First programme");
    assert_eq!(db.channels[0].programmes[1].title, "Second programme");
    assert_eq!(db.channels[2].programmes.len(), 1);
    assert_eq!(db.programmes, 5);
}

#[test]
fn logo_rules() {
    let xml = r#"<tv>
        <channel id="a">
            <display-name>A</display-name>
            <logo src=""/>
            <icon src="   "/>
        </channel>
        <channel id="b">
            <display-name>B</display-name>
            <logo src="first.png"/>
            <icon src="second.png"/>
        </channel>
    </tv>"#;
    let db = parse(xml);
    assert_eq!(db.channels[0].logo, None);
    assert_eq!(db.channels[1].logo.as_deref(), Some("second.png"));
}

#[test]
fn programme_icons() {
    let xml = r#"<tv>
        <channel id="c">
            <display-name>C</display-name>
            <icon src="logo.png"/>
        </channel>
        <programme channel="c" start="20240101000000">
            <title>Trimmed</title>
            <icon src="  a.jpg  "/>
            <icon src="ignored.jpg"/>
        </programme>
        <programme channel="c" start="20240101010000">
            <title>Blank first</title>
            <icon src=" "/>
            <icon src="b.jpg"></icon>
        </programme>
        <programme channel="c" start="20240101020000">
            <title>Rating badge only</title>
            <rating system="BBFC"><value>PG</value><icon src="pg.png"/></rating>
        </programme>
        <programme channel="c" start="20240101030000"><title>None</title></programme>
    </tv>"#;
    let db = parse(xml);
    let channel = &db.channels[0];
    // Programme icons never touch the channel logo.
    assert_eq!(channel.logo.as_deref(), Some("logo.png"));
    let programmes = &channel.programmes;
    assert_eq!(programmes[0].icon.as_deref(), Some("a.jpg"));
    assert_eq!(programmes[1].icon.as_deref(), Some("b.jpg"));
    // Icons nested in rating/star-rating are badges, not programme images.
    assert_eq!(programmes[2].icon, None);
    assert_eq!(programmes[3].icon, None);
}

#[test]
fn programme_icon_equal_to_channel_logo_is_dropped() {
    let xml = r#"<tv>
        <channel id="c"><display-name>C</display-name><icon src="logo.png "/></channel>
        <programme channel="c" start="20240101000000"><title>a</title><icon src="logo.png"/></programme>
        <programme channel="c" start="20240101010000"><title>b</title><icon src="b.jpg"/></programme>
        <programme channel="c" start="20240101020000"><title>c</title><icon src="c.jpg"/></programme>
    </tv>"#;
    let db = parse(xml);
    let programmes = &db.channels[0].programmes;
    assert_eq!(programmes[0].icon, None);
    assert_eq!(programmes[1].icon.as_deref(), Some("b.jpg"));
    assert_eq!(programmes[2].icon.as_deref(), Some("c.jpg"));
}

#[test]
fn single_repeated_programme_icon_is_a_channel_image() {
    let xml = r#"<tv>
        <channel id="hk"><display-name>HK</display-name><icon src="logo.png"/></channel>
        <channel id="one"><display-name>One</display-name></channel>
        <channel id="uk"><display-name>UK</display-name></channel>
        <programme channel="hk" start="20240101000000"><title>a</title><icon src="channel.png"/></programme>
        <programme channel="hk" start="20240101010000"><title>b</title></programme>
        <programme channel="hk" start="20240101020000"><title>c</title><icon src="channel.png"/></programme>
        <programme channel="one" start="20240101000000"><title>only</title><icon src="still.jpg"/></programme>
        <programme channel="one" start="20240101010000"><title>none</title></programme>
        <programme channel="uk" start="20240101000000"><title>x</title><icon src="x.jpg"/></programme>
        <programme channel="uk" start="20240101010000"><title>x</title><icon src="x.jpg"/></programme>
        <programme channel="uk" start="20240101020000"><title>y</title><icon src="y.jpg"/></programme>
    </tv>"#;
    let db = parse(xml);
    // ≥2 programmes with an icon, all the same URL: the channel's own image.
    assert!(db.channels[0].programmes.iter().all(|p| p.icon.is_none()));
    assert_eq!(db.channels[0].logo.as_deref(), Some("logo.png"));
    // A single programme with an icon is kept.
    assert_eq!(db.channels[1].programmes[0].icon.as_deref(), Some("still.jpg"));
    // Two distinct URLs: repeats are real programme stills and are kept.
    let uk = &db.channels[2].programmes;
    assert_eq!(uk[0].icon.as_deref(), Some("x.jpg"));
    assert_eq!(uk[1].icon.as_deref(), Some("x.jpg"));
    assert_eq!(uk[2].icon.as_deref(), Some("y.jpg"));
}

#[test]
fn entities_numeric_refs_and_cdata() {
    let xml = r#"<tv>
        <channel id="c"><display-name>C &amp; D</display-name></channel>
        <programme channel="c">
            <title>&lt;tag&gt; &#65;&#x42; &unknown;</title>
            <desc><![CDATA[raw <desc> & stuff]]></desc>
        </programme>
    </tv>"#;
    let db = parse(xml);
    assert_eq!(db.channels[0].names[0], "C & D");
    let programme = &db.channels[0].programmes[0];
    assert_eq!(programme.title, "<tag> AB &unknown;");
    assert_eq!(programme.desc.as_deref(), Some("raw <desc> & stuff"));
}

#[test]
fn empty_title_is_kept() {
    let xml = r#"<tv>
        <channel id="c"><display-name>C</display-name></channel>
        <programme channel="c"><desc>only desc</desc></programme>
    </tv>"#;
    let db = parse(xml);
    let programme = &db.channels[0].programmes[0];
    assert_eq!(programme.title, "");
    assert_eq!(programme.desc.as_deref(), Some("only desc"));
    assert_eq!(programme.start, 0);
    assert_eq!(programme.end, 0);
}

#[test]
fn truncated_document_is_an_error() {
    let error = parse_err(&fixture("truncated.xml"));
    assert!(matches!(error, Error::Xml(_)), "got {error:?}");
}

#[test]
fn invalid_utf8_is_replaced() {
    let mut xml = b"<tv><channel id=\"c\"><display-name>C</display-name></channel><programme channel=\"c\"><title>Bad "
        .to_vec();
    xml.push(0xFF);
    xml.extend_from_slice(b" title</title></programme></tv>");
    let db = parse_xmltv(&xml, &options(&[], "zh"), &|| false).unwrap();
    assert_eq!(db.channels[0].programmes[0].title, "Bad \u{FFFD} title");
}

#[test]
fn empty_documents() {
    for xml in ["", "<tv></tv>"] {
        let db = parse(xml);
        assert_eq!(db.channels.len(), 0);
        assert_eq!(db.programmes, 0);
    }
}

#[test]
fn timestamps() {
    let xml = fixture("time.xml");
    let tz = [0i64, 8 * 3_600_000];
    let db = parse_xmltv(xml.as_bytes(), &options(&tz, "zh"), &|| false).unwrap();
    let programmes = &db.channels[0].programmes;
    assert_eq!(programmes.len(), 9);
    let by_title = |title: &str| -> &mytv_core::Programme {
        programmes
            .iter()
            .find(|programme| programme.title == title)
            .unwrap_or_else(|| panic!("missing programme {title}"))
    };

    let at_04_utc = 1_704_081_600_000;
    let at_05_utc = 1_704_085_200_000;
    let at_17_30_utc = 1_704_130_200_000;

    // Local wall clock 12:00 in +08:00.
    assert_eq!(by_title("local").start, at_04_utc);
    assert_eq!(by_title("local").end, at_05_utc);
    // Explicit +0800.
    assert_eq!(by_title("plus").start, at_04_utc);
    assert_eq!(by_title("plus").end, at_05_utc);
    // Explicit -0530.
    assert_eq!(by_title("minus").start, at_17_30_utc);
    // Trailing garbage after the digits is not a zone: SimpleDateFormat fails → 0.
    assert_eq!(by_title("trailing").start, 0);
    // Invalid zone (hour out of range) fails instead of falling back to local time.
    assert_eq!(by_title("badzone").start, 0);
    assert_eq!(by_title("badzone").end, 0);
    // Too short / invalid date.
    assert_eq!(by_title("short").start, 0);
    assert_eq!(by_title("short").end, 0);
    // A zone must be separated by whitespace; without it SimpleDateFormat fails.
    assert_eq!(by_title("nospace").start, 0);
    assert_eq!(by_title("nospace").end, 0);
    // GMT+08:00 is parsed as an explicit zone by SimpleDateFormat.
    assert_eq!(by_title("gmt").start, at_04_utc);
    // Trimmed 14 digits are local time.
    assert_eq!(by_title("gmt").end, at_05_utc);
    // 2024-02-30 does not exist.
    assert_eq!(by_title("invalid day").start, 0);
    assert_eq!(by_title("invalid day").end, 0);

    // Programmes are sorted by start, so zero timestamps come first.
    assert_eq!(programmes[0].start, 0);
    assert_eq!(programmes[programmes.len() - 1].title, "minus");
}

#[test]
fn source_time_zone_shift() {
    let xml = r#"<tv>
        <channel id="c"><display-name>C</display-name></channel>
        <programme channel="c" start="20240101120000" stop="20240101130000"><title>a</title></programme>
        <programme channel="c" start="20240101140000"><title>b</title></programme>
    </tv>"#;
    let opts = Options {
        tz_table: &[],
        preferred_language: "zh",
        time_zone_offset_hours: 8,
    };
    let db = parse_xmltv(xml.as_bytes(), &opts, &|| false).unwrap();
    let programmes = &db.channels[0].programmes;
    let shift = 8 * 3_600_000;
    assert_eq!(programmes[0].start, 1_704_110_400_000 + shift);
    assert_eq!(programmes[0].end, 1_704_114_000_000 + shift);
    // end == 0 is not shifted.
    assert_eq!(programmes[1].start, 1_704_117_600_000 + shift);
    assert_eq!(programmes[1].end, 0);
}

#[test]
fn cancel_returns_cancelled() {
    let mut xml = String::from("<tv>");
    for _ in 0..5000 {
        xml.push_str("<x/>");
    }
    xml.push_str("</tv>");
    let error = parse_xmltv(xml.as_bytes(), &options(&[], "zh"), &|| true).unwrap_err();
    assert!(matches!(error, Error::Cancelled), "got {error:?}");
}

#[test]
fn self_closing_elements() {
    let xml = r#"<tv>
        <channel id="empty"/>
        <display-name>Stray</display-name>
        <channel id="no-names"/>
        <channel id="good"><display-name>Good</display-name></channel>
        <programme channel="good"/>
        <programme channel="good"><title>With title</title></programme>
        <programme channel="unknown"/>
    </tv>"#;
    let db = parse(xml);
    assert_eq!(db.channels.len(), 1);
    assert_eq!(db.channels[0].id, "good");
    assert_eq!(db.channels[0].names, vec!["Good".to_string()]);
    assert_eq!(db.channels[0].programmes.len(), 2);
    assert_eq!(db.channels[0].programmes[0].title, "");
    assert_eq!(db.channels[0].programmes[1].title, "With title");
}

#[test]
fn nested_text_is_concatenated() {
    let xml = r#"<tv>
        <channel id="c"><display-name>C</display-name></channel>
        <programme channel="c"><title>a<b>c</b>d</title></programme>
    </tv>"#;
    let db = parse(xml);
    assert_eq!(db.channels[0].programmes[0].title, "acd");
}

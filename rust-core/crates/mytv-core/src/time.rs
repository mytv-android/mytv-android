//! Timestamp parsing and fixed-point local-time -> UTC conversion.
//!
//! No time-zone database is used: the caller passes a table of
//! (segment_start_millis, utc_offset_millis) pairs sampled by Kotlin.

/// Parse an XMLTV timestamp attribute.
///
/// Returns 0 for missing / malformed input, matching the Kotlin parser.
pub(crate) fn parse_time(raw: Option<&str>, tz_table: &[i64]) -> i64 {
    match raw {
        Some(s) => parse_timestamp(s, tz_table),
        None => 0,
    }
}

fn parse_timestamp(input: &str, tz_table: &[i64]) -> i64 {
    let s = input.trim();
    let bytes = s.as_bytes();
    if bytes.len() < 14 {
        return 0;
    }
    let head = &bytes[..14];
    if !head.iter().all(|b| b.is_ascii_digit()) {
        return 0;
    }

    let year = digits(&head[0..4]);
    let month = digits(&head[4..6]);
    let day = digits(&head[6..8]);
    let hour = digits(&head[8..10]);
    let minute = digits(&head[10..12]);
    let second = digits(&head[12..14]);

    if !valid_fields(year, month, day, hour, minute, second) {
        return 0;
    }

    let days = match days_from_civil(year, month as u32, day as u32) {
        Some(d) => d,
        None => return 0,
    };
    let secs = match days
        .checked_mul(86_400)
        .and_then(|v| v.checked_add(hour * 3_600 + minute * 60 + second))
    {
        Some(v) => v,
        None => return 0,
    };
    let local_ms = match secs.checked_mul(1_000) {
        Some(v) => v,
        None => return 0,
    };

    // The first 14 bytes are ASCII digits, so slicing at 14 is a char boundary.
    let rest = &s[14..];
    if rest.is_empty() {
        return local_to_utc(local_ms, tz_table);
    }
    // SimpleDateFormat 只在 14 位数字后跟空白时才接受时区；其余整串解析失败 → 0，
    // 不能回退成本地时间。
    if !rest.starts_with(|c: char| c.is_whitespace()) {
        return 0;
    }
    match parse_zone(rest) {
        Some(offset_ms) => local_ms.wrapping_sub(offset_ms),
        None => 0,
    }
}

fn digits(b: &[u8]) -> i64 {
    let mut v: i64 = 0;
    for &c in b {
        v = v * 10 + (c - b'0') as i64;
    }
    v
}

fn valid_fields(year: i64, month: i64, day: i64, hour: i64, minute: i64, second: i64) -> bool {
    if !(1..=12).contains(&month) {
        return false;
    }
    let max_day = days_in_month(year, month);
    (1..=max_day).contains(&day) && (0..=23).contains(&hour) && (0..=59).contains(&minute) && (0..=59).contains(&second)
}

fn is_leap(year: i64) -> bool {
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
}

fn days_in_month(year: i64, month: i64) -> i64 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 if is_leap(year) => 29,
        2 => 28,
        _ => 0,
    }
}

/// Proleptic-Gregorian civil date to days since 1970-01-01 (Howard Hinnant's algorithm).
fn days_from_civil(year: i64, month: u32, day: u32) -> Option<i64> {
    let y = if month <= 2 { year.checked_sub(1)? } else { year };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400; // [0, 399]
    let mp = ((month + 9) % 12) as i64;
    let doy = (153 * mp + 2) / 5 + day as i64 - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era.checked_mul(146_097)?.checked_add(doe)?.checked_sub(719_468)
}

/// Parse the zone accepted by `SimpleDateFormat` pattern `Z` after the 14 digits.
///
/// Accepts `+HHMM`/`-HHMM`, and `GMT`/`UTC` optionally followed by `±HH:MM`
/// (Java's RFC822 zone rejects the bare colon form and `GMT+HHMM`).
/// Returns the offset in milliseconds.
fn parse_zone(rest: &str) -> Option<i64> {
    let t = rest.trim_start();
    let b = t.as_bytes();
    if b.is_empty() {
        return None;
    }
    if b[0] == b'+' || b[0] == b'-' {
        let sign: i64 = if b[0] == b'-' { -1 } else { 1 };
        let p = &b[1..];
        if p.len() >= 4 && p[..4].iter().all(|c| c.is_ascii_digit()) {
            let hh = digits(&p[0..2]);
            let mm = digits(&p[2..4]);
            if hh > 23 || mm > 59 {
                return None;
            }
            return Some(sign * (hh * 60 + mm) * 60_000);
        }
        return None;
    }
    if b.len() < 3 {
        return None;
    }
    let prefix = [b[0] | 0x20, b[1] | 0x20, b[2] | 0x20];
    if prefix != *b"gmt" && prefix != *b"utc" {
        return None;
    }
    let after = &b[3..];
    if after.is_empty() {
        return Some(0);
    }
    if after.len() >= 6
        && (after[0] == b'+' || after[0] == b'-')
        && after[3] == b':'
        && after[1..3].iter().all(|c| c.is_ascii_digit())
        && after[4..6].iter().all(|c| c.is_ascii_digit())
    {
        let sign: i64 = if after[0] == b'-' { -1 } else { 1 };
        let hh = digits(&after[1..3]);
        let mm = digits(&after[4..6]);
        if hh > 23 || mm > 59 {
            return None;
        }
        return Some(sign * (hh * 60 + mm) * 60_000);
    }
    None
}

fn offset_for(t: i64, tz_table: &[i64]) -> i64 {
    if tz_table.len() < 2 {
        return 0;
    }
    let mut offset = tz_table[1];
    let mut i = 0;
    while i + 1 < tz_table.len() {
        if tz_table[i] <= t {
            offset = tz_table[i + 1];
        } else {
            break;
        }
        i += 2;
    }
    offset
}

/// Interpret `local_ms` as wall-clock time in the device time zone.
///
/// Fixed-point iteration: the UTC instant decides which segment applies.
fn local_to_utc(local_ms: i64, tz_table: &[i64]) -> i64 {
    let mut utc = local_ms;
    for _ in 0..2 {
        utc = local_ms.wrapping_sub(offset_for(utc, tz_table));
    }
    utc
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn civil_days_epoch() {
        assert_eq!(days_from_civil(1970, 1, 1), Some(0));
        assert_eq!(days_from_civil(2024, 1, 1), Some(19_723));
    }

    #[test]
    fn short_and_garbage() {
        assert_eq!(parse_timestamp("20240101", &[]), 0);
        assert_eq!(parse_timestamp("notatimestamp00", &[]), 0);
        assert_eq!(parse_timestamp("20241301120000", &[]), 0);
    }

    /// Zone forms verified against `SimpleDateFormat("yyyyMMddHHmmss Z")` on the JVM.
    #[test]
    fn java_zone_forms() {
        let noon_utc = 1_704_110_400_000; // 2024-01-01 12:00 UTC (empty table = UTC)
        let plus8 = 1_704_081_600_000;
        let minus_0530 = 1_704_130_200_000;
        assert_eq!(parse_timestamp("20240101120000 GMT+08:00", &[]), plus8);
        assert_eq!(parse_timestamp("20240101120000 gmt-05:30", &[]), minus_0530);
        assert_eq!(parse_timestamp("20240101120000 GMT", &[]), noon_utc);
        assert_eq!(parse_timestamp("20240101120000 UTC", &[]), noon_utc);
        assert_eq!(parse_timestamp("20240101120000 +0800junk", &[]), plus8);
        assert_eq!(parse_timestamp("20240101120000 GMT+0800", &[]), 0);
        assert_eq!(parse_timestamp("20240101120000 +08:00", &[]), 0);
        assert_eq!(parse_timestamp("20240101120000+0800", &[]), 0);
        assert_eq!(parse_timestamp("20240101120000 +9999", &[]), 0);
    }
}

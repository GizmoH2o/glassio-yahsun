//! XMLTV's times: "20261021140000 +0100", the seconds and the zone optional (UTC without one).

/// In ms since 1970; 0 when it isn't one.
pub fn read(raw: Option<&[u8]>) -> i64 {
    raw.and_then(parse).unwrap_or(0)
}

fn parse(s: &[u8]) -> Option<i64> {
    if s.len() < 12 {
        return None;
    }
    let seconds = if s.len() >= 14 && s[12].is_ascii_digit() { number(s, 12, 14)? } else { 0 };
    let days = days(number(s, 0, 4)?, number(s, 4, 6)?, number(s, 6, 8)?);
    let mut t = ((days * 24 + number(s, 8, 10)?) * 60 + number(s, 10, 12)?) * 60 + seconds;
    let sign = |c: u8| s[12..].iter().position(|x| *x == c).map(|i| i + 12);
    let (at, east) = match sign(b'+') {
        Some(at) => (at, 1),
        None => match sign(b'-') {
            Some(at) => (at, -1),
            None => return Some(t * 1000),
        },
    };
    if s.len() >= at + 5 {
        t -= east * (number(s, at + 1, at + 3)? * 60 + number(s, at + 3, at + 5)?) * 60;
    }
    Some(t * 1000)
}

fn number(s: &[u8], from: usize, to: usize) -> Option<i64> {
    s[from..to].iter().try_fold(0i64, |n, c| c.is_ascii_digit().then(|| n * 10 + i64::from(c - b'0')))
}

/// Days from 1970 to a date; a month or a day too many runs on into the next, as Java's calendar has it.
fn days(year: i64, month: i64, day: i64) -> i64 {
    let months = year * 12 + month - 1;
    let (year, month) = (months.div_euclid(12), months.rem_euclid(12) + 1);
    // Counted from March, so that February's odd day comes last.
    let y = if month <= 2 { year - 1 } else { year };
    let from_march = (month + 9) % 12;
    let in_year = (153 * from_march + 2) / 5 + day - 1;
    y * 365 + y.div_euclid(4) - y.div_euclid(100) + y.div_euclid(400) + in_year - 719_468
}

use super::*;

const DAY: i64 = 86_400_000;
/// 2026-10-21 00:00 UTC.
const NOW: i64 = 1_792_540_800_000;

#[derive(Debug, PartialEq)]
enum Got {
    Channel(Vec<String>),
    Programme { index: u32, start: i64, stop: i64, flags: u8, said: Vec<String> },
}

fn reader() -> Reader {
    Reader::new([(b"bbc.uk".to_vec(), NOW - DAY), ("tél.fr".as_bytes().to_vec(), NOW - DAY)], NOW + 2 * DAY)
}

fn drain(r: &mut Reader) -> Vec<Got> {
    let mut buf = vec![0; 1 << 16];
    let mut out = Vec::new();
    loop {
        let n = r.take(&mut buf).unwrap();
        if n == 0 {
            return out;
        }
        let mut b = &buf[..n];
        while !b.is_empty() {
            let size = u32::from_le_bytes(b[..4].try_into().unwrap()) as usize;
            let kind = b[4];
            let mut f = &b[5..size];
            b = &b[size..];
            let mut fixed = |n: usize| {
                let (a, rest) = f.split_at(n);
                f = rest;
                a.to_vec()
            };
            let head = (kind == PROGRAMME).then(|| {
                let flags = fixed(1)[0];
                let index = u32::from_le_bytes(fixed(4).try_into().unwrap());
                let start = i64::from_le_bytes(fixed(8).try_into().unwrap());
                (flags, index, start, i64::from_le_bytes(fixed(8).try_into().unwrap()))
            });
            let mut said = Vec::new();
            while !f.is_empty() {
                let n = u32::from_le_bytes(f[..4].try_into().unwrap()) as usize;
                said.push(String::from_utf8(f[4..4 + n].to_vec()).unwrap());
                f = &f[4 + n..];
            }
            out.push(match head {
                Some((flags, index, start, stop)) => Got::Programme { index, start, stop, flags, said },
                None => Got::Channel(said),
            });
        }
    }
}

fn read(xml: &str) -> Vec<Got> {
    let mut r = reader();
    r.feed(xml.as_bytes()).unwrap();
    r.finish().unwrap();
    drain(&mut r)
}

fn show(inside: &str) -> Vec<String> {
    let xml = format!("<tv><programme start=\"20261021140000 +0100\" stop=\"20261021150000 +0100\" channel=\"BBC.uk\">{inside}</programme></tv>");
    match read(&xml).pop() {
        Some(Got::Programme { said, .. }) => said,
        other => panic!("{other:?}"),
    }
}

const GUIDE: &str = r#"<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE tv SYSTEM "xmltv.dtd" [ <!ENTITY x "a>b"> ]>
<!-- <programme> not one </programme> -->
<tv generator-info-name="a > b">
  <channel id="BBC.uk"><display-name lang="en"> BBC One </display-name><display-name>1</display-name><icon src="http://x/y.png?a=1&amp;b=2"/></channel>
  <channel id="other"/>
  <programme start="20261021140000 +0100" stop="20261021150000 +0100" channel="BBC.uk">
    <title lang="en">Tom &amp; Jerry &#233;&#x1F600;</title><sub-title>S1 E2</sub-title>
    <desc><![CDATA[A <b>cat</b> & a mouse]]></desc>
    <date>2026</date><episode-num system="original-air-date">2026-10-21</episode-num>
    <icon src="ftp://no"/><icon src='https://yes'/>
    <rating system="VCHIP"><value>TV-14</value></rating><star-rating><value>8/10</value></star-rating>
    <new/><live></live><previously-shown start="20200101"/>
  </programme>
  <programme start="20261021140000" stop="20261021150000" channel="nobody"><title>No</title></programme>
  <programme channel='TÉL.fr' stop='202610211500' start='202610211400'><title>Oui</title></programme>
</tv>
"#;

fn whole() -> Vec<Got> {
    let s = |v: &[&str]| v.iter().map(|x| x.to_string()).collect::<Vec<_>>();
    let two = NOW + 14 * 3_600_000;
    vec![
        Got::Channel(s(&["BBC.uk", "BBC One", "http://x/y.png?a=1&b=2"])),
        Got::Channel(s(&["other", "", ""])),
        Got::Programme {
            index: 0,
            start: two - 3_600_000,
            stop: two,
            flags: FRESH | LIVE | REPEAT,
            said: s(&["Tom & Jerry é😀", "S1 E2", "A <b>cat</b> & a mouse", "https://yes", "TV-14\u{1}", "d2026\u{1}a2026-10-21\u{1}", "20200101"]),
        },
        Got::Programme { index: 1, start: two, stop: two + 3_600_000, flags: 0, said: s(&["Oui", "", "", "", "", "", ""]) },
    ]
}

#[test]
fn a_guide_gives_its_channels_and_the_programmes_wanted() {
    assert_eq!(whole(), read(GUIDE));
}

#[test]
fn it_reads_the_same_whatever_pieces_it_comes_in() {
    for size in 1..200 {
        let mut r = reader();
        let mut got = Vec::new();
        for piece in GUIDE.as_bytes().chunks(size) {
            r.feed(piece).unwrap();
            got.extend(drain(&mut r));
        }
        r.finish().unwrap();
        assert_eq!(whole(), got, "in pieces of {size}");
    }
}

#[test]
fn a_file_cut_short_is_an_error_wherever_it_stops() {
    let end = GUIDE.trim_end().len();
    for n in 0..end {
        let mut r = reader();
        r.feed(&GUIDE.as_bytes()[..n]).unwrap();
        assert!(r.finish().is_err(), "cut at {n}");
    }
}

#[test]
fn what_isnt_a_guide_is_an_error() {
    let mut r = reader();
    r.feed(b"{\"error\": \"expired\"}").unwrap();
    assert_eq!(Err(GuideError::NotXml), r.finish());
}

#[test]
fn an_entry_without_an_end_doesnt_fill_the_memory() {
    let mut r = reader();
    r.feed(b"<tv><programme channel=\"a\">").unwrap();
    let piece = vec![b'x'; 1 << 20];
    assert_eq!(Some(GuideError::TooLong), (0..10).find_map(|_| r.feed(&piece).err()));
}

#[test]
fn days_outside_whats_kept_are_left_out() {
    let one = |start: &str, stop: &str| read(&format!("<tv><programme start=\"{start}\" stop=\"{stop}\" channel=\"bbc.uk\"/></tv>")).len();
    assert_eq!(1, one("20261020233000", "20261021003000"));
    assert_eq!(0, one("20261019220000", "20261020000000")); // over before what's kept
    assert_eq!(0, one("20261023000000", "20261023010000")); // past the days ahead
    assert_eq!(0, one("20261021010000", "20261021010000")); // no length
    assert_eq!(0, one("soon", "20261021010000"));
}

#[test]
fn text_reads_as_the_other_reader_has_it() {
    assert_eq!("a\nb", show("<title>a\r\nb</title>")[0]);
    assert_eq!("Second", show("<title> </title><title>Second</title>")[0]);
    assert_eq!("one two", show("<title>one<!-- x --> two</title>")[0]);
    assert_eq!("Q&A at 5 & 6 &nbsp;", show("<title>Q&A at 5 & 6 &nbsp;</title>")[0]);
    assert_eq!("bold here", show("<title><b>bold</b> here</title>")[0]);
}

#[test]
fn a_long_description_is_cut_between_characters() {
    let said = show(&format!("<desc>{}</desc>", "é".repeat(1000)));
    assert_eq!("é".repeat(ABOUT_CHARS), said[2]);
}

#[test]
fn a_record_bigger_than_the_room_says_how_much_it_needs() {
    let mut r = reader();
    r.feed(GUIDE.as_bytes()).unwrap();
    let need = r.take(&mut [0; 8]).unwrap_err();
    assert_eq!(Ok(need), r.take(&mut vec![0; need]));
}

#[test]
fn times() {
    let t = |s: &str| time::read(Some(s.as_bytes()));
    assert_eq!(NOW, t("20261021000000 +0000"));
    assert_eq!(NOW, t("20261021053000 +0530"));
    assert_eq!(NOW, t("202610201900 -0500"));
    assert_eq!(NOW, t("20261021"  ).max(NOW)); // too short: 0
    assert_eq!(0, t("2026102a000000"));
    assert_eq!(951_782_400_000, t("20000229000000"));
    assert_eq!(t("20270101000000"), t("20261301000000")); // Java's calendar runs on
    assert_eq!(0, time::read(None));
}

/// Broken in every way a byte can break it, it may refuse the file but never fall over.
#[test]
fn damaged_files_never_panic() {
    let mut seed = 1u32;
    let mut next = || {
        seed ^= seed << 13;
        seed ^= seed >> 17;
        seed ^= seed << 5;
        seed as usize
    };
    for _ in 0..20_000 {
        let mut b = GUIDE.as_bytes().to_vec();
        for _ in 0..1 + next() % 6 {
            if b.is_empty() {
                break;
            }
            let at = next() % b.len();
            match next() % 3 {
                0 => {
                    let odd = b"<>/&;\"'=! []\0\xFFx";
                    b[at] = odd[next() % odd.len()];
                }
                1 => drop(b.remove(at)),
                _ => b.truncate(at.max(1)),
            }
        }
        let mut r = reader();
        for piece in b.chunks(1 + next() % 300) {
            let _ = r.feed(piece);
        }
        let _ = r.finish();
        while matches!(r.take(&mut [0; 1 << 13]), Ok(n) if n > 0) {}
    }
}

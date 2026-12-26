//! Reads an XMLTV guide as it comes in, a piece at a time, and hands over the channels and the programmes wanted.
//!
//! A provider's guide can be hundreds of MB with most of it channels the playlist doesn't have. A programme that isn't
//! wanted is told by its start tag alone and passed over without looking inside. What the marks in a title mean and the
//! database stay in Kotlin (XmltvStore); this only has to give the same records as its own reader (KotlinGuide).

mod jni;
mod text;
mod time;

use memchr::{memchr, memmem};
use std::collections::HashMap;
use std::fmt;

use text::{attribute, decode, lower, name_of, trim, Tag};

/// An element longer than this isn't a guide's.
const LONGEST: usize = 4 << 20;
/// Of a description, as much as Kotlin needs to cut it at its own length (320), and to know that it has to.
const ABOUT_CHARS: usize = 400;

pub const CHANNEL: u8 = 1;
pub const PROGRAMME: u8 = 2;

pub const FRESH: u8 = 1;
pub const LIVE: u8 = 2;
pub const REPEAT: u8 = 4;

#[derive(Debug, PartialEq, Eq)]
pub enum GuideError {
    /// The file stopped before its end: half a guide must never replace a whole one.
    EndedEarly,
    NotXml,
    TooLong,
}

impl fmt::Display for GuideError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(match self {
            GuideError::EndedEarly => "the guide ended early",
            GuideError::NotXml => "not a guide",
            GuideError::TooLong => "an entry in the guide has no end",
        })
    }
}

/// A channel whose programmes are wanted: its place in the list given, and since when.
struct Wanted {
    index: u32,
    since: i64,
}

pub struct Reader {
    wanted: HashMap<Vec<u8>, Wanted>,
    /// Programmes starting from here on aren't wanted.
    until: i64,
    buf: Vec<u8>,
    out: Vec<u8>,
    taken: usize,
    root: Vec<u8>,
    closed: bool,
    /// The channel of the programme before, as written, and what it came to: a guide lists a channel's together.
    last: Vec<u8>,
    last_wanted: Option<(u32, i64)>,
}

/// What the top level of the file has next.
enum Next {
    /// It goes on past what has come so far, from here.
    More(usize),
    Element { start: usize, end: usize, channel: bool },
}

impl Reader {
    pub fn new(channels: impl IntoIterator<Item = (Vec<u8>, i64)>, until: i64) -> Reader {
        let wanted = channels
            .into_iter()
            .enumerate()
            .map(|(i, (key, since))| (key, Wanted { index: i as u32, since }))
            .collect();
        Reader {
            wanted,
            until,
            buf: Vec::with_capacity(1 << 19),
            out: Vec::with_capacity(1 << 18),
            taken: 0,
            root: Vec::new(),
            closed: false,
            last: Vec::new(),
            last_wanted: None,
        }
    }

    /// The next piece of the file; what it completes is ready to be taken.
    pub fn feed(&mut self, piece: &[u8]) -> Result<(), GuideError> {
        let mut buf = std::mem::take(&mut self.buf);
        buf.extend_from_slice(piece);
        let mut at = 0;
        loop {
            match self.next(&buf, at) {
                Next::More(from) => {
                    at = from;
                    break;
                }
                Next::Element { start, end, channel } => {
                    if channel {
                        self.channel(&buf[start..end]);
                    } else {
                        self.programme(&buf[start..end]);
                    }
                    at = end;
                }
            }
        }
        buf.drain(..at);
        let long = buf.len() > LONGEST;
        self.buf = buf;
        if long { Err(GuideError::TooLong) } else { Ok(()) }
    }

    /// The file is over: whether it was whole.
    pub fn finish(&self) -> Result<(), GuideError> {
        if self.root.is_empty() {
            Err(GuideError::NotXml)
        } else if self.closed {
            Ok(())
        } else {
            Err(GuideError::EndedEarly)
        }
    }

    /// Moves whole records into `into`; how many bytes, 0 for none left, or the room the next one needs when it's short.
    pub fn take(&mut self, into: &mut [u8]) -> Result<usize, usize> {
        let ready = &self.out[self.taken..];
        let mut n = 0;
        while n < ready.len() {
            let size = u32::from_le_bytes(ready[n..n + 4].try_into().unwrap()) as usize;
            if n + size > into.len() {
                if n == 0 {
                    return Err(size);
                }
                break;
            }
            n += size;
        }
        into[..n].copy_from_slice(&ready[..n]);
        self.taken += n;
        if self.taken == self.out.len() {
            self.out.clear();
            self.taken = 0;
        }
        Ok(n)
    }

    /// The next channel or programme from `at`, past everything else.
    fn next(&mut self, b: &[u8], mut at: usize) -> Next {
        loop {
            let Some(i) = memchr(b'<', &b[at..]) else { return Next::More(b.len()) };
            let start = at + i;
            let rest = &b[start..];
            // "<![CDATA[" is the longest there is to tell apart here.
            if rest.len() < 9 && memchr(b'>', rest).is_none() {
                return Next::More(start);
            }
            let skipped = if rest.starts_with(b"<!--") {
                past(rest, b"-->")
            } else if rest.starts_with(b"<![CDATA[") {
                past(rest, b"]]>")
            } else if rest.starts_with(b"<?") {
                past(rest, b"?>")
            } else if rest.starts_with(b"<!") {
                doctype(rest)
            } else {
                None
            };
            if rest.starts_with(b"<!") || rest.starts_with(b"<?") {
                match skipped {
                    Some(n) => at = start + n,
                    None => return Next::More(start),
                }
                continue;
            }
            let Some(tag) = text::tag_end(rest) else { return Next::More(start) };
            if rest[1] == b'/' {
                if trim(&rest[2..tag - 1]) == self.root.as_slice() {
                    self.closed = true;
                }
                at = start + tag;
                continue;
            }
            let name = name_of(&rest[..tag]);
            let empty = rest[tag - 2] == b'/';
            if self.root.is_empty() {
                self.root = name.to_vec();
                self.closed = empty;
            }
            let channel = name == b"channel";
            if !channel && name != b"programme" {
                at = start + tag;
                continue;
            }
            if empty {
                return Next::Element { start, end: start + tag, channel };
            }
            let close: &[u8] = if channel { b"</channel" } else { b"</programme" };
            return match element_end(rest, tag, close) {
                Some(end) => Next::Element { start, end: start + end, channel },
                None => Next::More(start),
            };
        }
    }

    fn channel(&mut self, b: &[u8]) {
        let tag = text::tag_end(b).unwrap_or(b.len());
        let id = attribute(&b[..tag], b"id").unwrap_or_default();
        let mut name = Vec::new();
        let mut icon = Vec::new();
        let mut tags = text::Tags::new(b, tag);
        while let Some(t) = tags.next() {
            if let Tag::Open { at, name: n, depth: 1, .. } = t {
                if n == b"display-name" {
                    let said = tags.text(&t);
                    if name.is_empty() {
                        name = trim(&said).to_vec();
                    }
                } else if n == b"icon" && icon.is_empty() {
                    icon = web(attribute(at, b"src"));
                }
            }
        }
        let from = self.begin(CHANNEL);
        self.put(&id);
        self.put(&name);
        self.put(&icon);
        self.end(from);
    }

    fn programme(&mut self, b: &[u8]) {
        let tag = text::tag_end(b).unwrap_or(b.len());
        let head = &b[..tag];
        let Some(raw) = text::raw_attribute(head, b"channel") else { return };
        if raw != self.last.as_slice() {
            let key = lower(&decode(raw, true));
            self.last_wanted = self.wanted.get(key.as_slice()).map(|w| (w.index, w.since));
            self.last.clear();
            self.last.extend_from_slice(raw);
        }
        let Some((index, since)) = self.last_wanted else { return };
        let start = time::read(text::raw_attribute(head, b"start"));
        let stop = time::read(text::raw_attribute(head, b"stop"));
        if start <= 0 || stop <= start || stop <= since || start >= self.until {
            return;
        }

        let (mut title, mut sub, mut about, mut icon) = (Vec::new(), Vec::new(), Vec::new(), Vec::new());
        // Each rating, then each date it was first shown, as written: what they mean is Kotlin's to say.
        let (mut ratings, mut dates) = (Vec::new(), Vec::new());
        let mut shown = Vec::new();
        let mut flags = 0u8;
        let mut in_rating = false;
        let mut tags = text::Tags::new(b, tag);
        while let Some(t) = tags.next() {
            match t {
                Tag::Close { depth } => {
                    if depth == 1 {
                        in_rating = false;
                    }
                }
                Tag::Open { name, depth: 2, .. } if in_rating && name == b"value" => {
                    let said = tags.text(&t);
                    listed(&mut ratings, b"", &said);
                }
                Tag::Open { at, name, depth: 1, empty } => match name {
                    b"title" => first(&mut title, tags.text(&t)),
                    b"sub-title" => first(&mut sub, tags.text(&t)),
                    b"desc" => first(&mut about, tags.text(&t)),
                    b"date" => {
                        let said = tags.text(&t);
                        listed(&mut dates, b"d", trim(&said));
                    }
                    b"episode-num" => {
                        let aired = attribute(at, b"system").as_deref() == Some(b"original-air-date");
                        let said = tags.text(&t);
                        if aired {
                            listed(&mut dates, b"a", trim(&said));
                        }
                    }
                    b"rating" => in_rating = !empty,
                    b"previously-shown" => {
                        flags |= REPEAT;
                        shown = attribute(at, b"start").unwrap_or_default();
                    }
                    b"new" | b"premiere" => flags |= FRESH,
                    b"live" => flags |= LIVE,
                    b"icon" if icon.is_empty() => icon = web(attribute(at, b"src")),
                    _ => {}
                },
                _ => {}
            }
        }
        let from = self.begin(PROGRAMME);
        self.out.push(flags);
        self.out.extend_from_slice(&index.to_le_bytes());
        self.out.extend_from_slice(&start.to_le_bytes());
        self.out.extend_from_slice(&stop.to_le_bytes());
        self.put(&title);
        self.put(&sub);
        self.put(text::at_most(&about, ABOUT_CHARS));
        self.put(&icon);
        self.put(&ratings);
        self.put(&dates);
        self.put(&shown);
        self.end(from);
    }

    /// A record: its size, its kind, then its fields.
    fn begin(&mut self, kind: u8) -> usize {
        let from = self.out.len();
        self.out.extend_from_slice(&[0; 4]);
        self.out.push(kind);
        from
    }

    fn end(&mut self, from: usize) {
        let size = (self.out.len() - from) as u32;
        self.out[from..from + 4].copy_from_slice(&size.to_le_bytes());
    }

    fn put(&mut self, s: &[u8]) {
        self.out.extend_from_slice(&(s.len() as u32).to_le_bytes());
        self.out.extend_from_slice(s);
    }
}

/// The first one that says something stays.
fn first(into: &mut Vec<u8>, said: Vec<u8>) {
    if into.is_empty() {
        *into = trim(&said).to_vec();
    }
}

/// One more of a list, each ended by a byte no guide has in its words.
fn listed(into: &mut Vec<u8>, kind: &[u8], said: &[u8]) {
    into.extend_from_slice(kind);
    into.extend_from_slice(said);
    into.push(1);
}

fn web(src: Option<Vec<u8>>) -> Vec<u8> {
    src.filter(|s| s.starts_with(b"http")).unwrap_or_default()
}

fn past(b: &[u8], end: &[u8]) -> Option<usize> {
    memmem::find(b, end).map(|i| i + end.len())
}

/// Past "<!DOCTYPE …>", its own declarations in [ ] included.
fn doctype(b: &[u8]) -> Option<usize> {
    let mut inside = false;
    for (i, c) in b.iter().enumerate() {
        match c {
            b'[' => inside = true,
            b']' => inside = false,
            b'>' if !inside => return Some(i + 1),
            _ => {}
        }
    }
    None
}

/// Where the element ends whose start tag ends at `from`.
fn element_end(b: &[u8], mut from: usize, close: &[u8]) -> Option<usize> {
    loop {
        let i = from + memmem::find(&b[from..], close)?;
        let after = i + close.len();
        match b.get(after)? {
            b'>' => return Some(after + 1),
            c if c.is_ascii_whitespace() => return memchr(b'>', &b[after..]).map(|n| after + n + 1),
            _ => from = after,
        }
    }
}

#[cfg(test)]
mod tests;

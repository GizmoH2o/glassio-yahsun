//! Tags, attributes and text, as Android's own XML reader gives them.

use memchr::{memchr, memmem};
use std::borrow::Cow;

/// Where the tag at the start of `b` ends (past its '>'), one inside quotes not counted.
pub fn tag_end(b: &[u8]) -> Option<usize> {
    let mut quote = 0u8;
    for (i, &c) in b.iter().enumerate() {
        if quote != 0 {
            if c == quote {
                quote = 0;
            }
        } else if c == b'>' {
            return Some(i + 1);
        } else if c == b'"' || c == b'\'' {
            quote = c;
        }
    }
    None
}

/// The name in a start tag ("<name …>").
pub fn name_of(tag: &[u8]) -> &[u8] {
    let b = &tag[1..];
    let n = b.iter().position(|c| c.is_ascii_whitespace() || *c == b'>' || *c == b'/').unwrap_or(b.len());
    &b[..n]
}

/// An attribute's value as written, entities and all.
pub fn raw_attribute<'a>(tag: &'a [u8], name: &[u8]) -> Option<&'a [u8]> {
    let mut b = &tag[(1 + name_of(tag).len()).min(tag.len())..];
    loop {
        let eq = memchr(b'=', b)?;
        let said = trim(&b[..eq]);
        let value = &b[eq + 1..];
        let open = value.iter().position(|c| !c.is_ascii_whitespace())?;
        let quote = value[open];
        if quote != b'"' && quote != b'\'' {
            return None;
        }
        let inside = &value[open + 1..];
        let n = memchr(quote, inside)?;
        if said == name {
            return Some(&inside[..n]);
        }
        b = &inside[n + 1..];
    }
}

pub fn attribute(tag: &[u8], name: &[u8]) -> Option<Vec<u8>> {
    raw_attribute(tag, name).map(|v| decode(v, true).into_owned())
}

/// Without what's at or under a space at either end (Java's trim).
pub fn trim(b: &[u8]) -> &[u8] {
    let Some(from) = b.iter().position(|c| *c > b' ') else { return &[] };
    let to = b.iter().rposition(|c| *c > b' ').map_or(from, |i| i + 1);
    &b[from..to]
}

/// Lowercase, as Kotlin has the playlist's own guide ids.
pub fn lower(b: &[u8]) -> Vec<u8> {
    if b.is_ascii() {
        b.to_ascii_lowercase()
    } else {
        String::from_utf8_lossy(b).to_lowercase().into_bytes()
    }
}

/// The first `chars` characters.
pub fn at_most(b: &[u8], chars: usize) -> &[u8] {
    if b.len() <= chars {
        return b;
    }
    let starts = b.iter().enumerate().filter(|(_, c)| **c & 0xC0 != 0x80);
    starts.skip(chars).map(|(i, _)| i).next().map_or(b, |i| &b[..i])
}

/// Text as it reads: entities resolved, line ends as one '\n' (in an attribute, white space as spaces).
pub fn decode(b: &[u8], attribute: bool) -> Cow<'_, [u8]> {
    let plain = b.iter().all(|c| *c != b'&' && *c != b'\r' && !(attribute && (*c == b'\n' || *c == b'\t')));
    if plain {
        return Cow::Borrowed(b);
    }
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        match b[i] {
            b'&' => {
                if let Some(n) = entity(&b[i..], &mut out) {
                    i += n;
                    continue;
                }
                out.push(b'&'); // "Tom & Jerry" written as it is: kept
            }
            b'\r' => {
                out.push(if attribute { b' ' } else { b'\n' });
                if b.get(i + 1) == Some(&b'\n') {
                    i += 1;
                }
            }
            b'\n' | b'\t' if attribute => out.push(b' '),
            c => out.push(c),
        }
        i += 1;
    }
    Cow::Owned(out)
}

/// The entity at the start of `b` added to `out`; its length, or None when it isn't one known.
fn entity(b: &[u8], out: &mut Vec<u8>) -> Option<usize> {
    let end = memchr(b';', &b[..b.len().min(12)])?;
    let name = &b[1..end];
    let c = match name {
        b"amp" => '&',
        b"lt" => '<',
        b"gt" => '>',
        b"quot" => '"',
        b"apos" => '\'',
        [b'#', b'x' | b'X', hex @ ..] => number(hex, 16)?,
        [b'#', digits @ ..] => number(digits, 10)?,
        _ => return None,
    };
    let mut utf8 = [0; 4];
    out.extend_from_slice(c.encode_utf8(&mut utf8).as_bytes());
    Some(end + 1)
}

fn number(b: &[u8], radix: u32) -> Option<char> {
    let s = std::str::from_utf8(b).ok()?;
    char::from_u32(u32::from_str_radix(s, radix).ok()?)
}

#[derive(Clone, Copy)]
pub enum Tag<'a> {
    /// A start tag: all of it, its name, how deep it is (1: straight under the element read), and whether it's "<a/>".
    Open { at: &'a [u8], name: &'a [u8], depth: u32, empty: bool },
    /// An end tag, and how deep that leaves it.
    Close { depth: u32 },
}

/// The tags inside one whole element.
pub struct Tags<'a> {
    b: &'a [u8],
    at: usize,
    depth: u32,
}

impl<'a> Tags<'a> {
    /// From past the element's own start tag, at `from`.
    pub fn new(b: &'a [u8], from: usize) -> Tags<'a> {
        Tags { b, at: from, depth: 1 }
    }

    pub fn next(&mut self) -> Option<Tag<'a>> {
        loop {
            if self.depth == 0 || self.at >= self.b.len() {
                return None;
            }
            self.at += memchr(b'<', &self.b[self.at..])?;
            let rest = &self.b[self.at..];
            if let Some(n) = not_a_tag(rest) {
                self.at += n;
                continue;
            }
            let n = tag_end(rest)?;
            self.at += n;
            let at = &rest[..n];
            if n > 1 && at[1] == b'/' {
                self.depth -= 1;
                return Some(Tag::Close { depth: self.depth });
            }
            let depth = self.depth;
            let empty = n > 2 && at[n - 2] == b'/';
            if !empty {
                self.depth += 1;
            }
            return Some(Tag::Open { at, name: name_of(at), depth, empty });
        }
    }

    /// The words of the element whose start tag was just given, to its end.
    pub fn text(&mut self, open: &Tag<'a>) -> Vec<u8> {
        let mut out = Vec::new();
        let Tag::Open { depth, empty: false, .. } = *open else { return out };
        while self.at < self.b.len() {
            let rest = &self.b[self.at..];
            let Some(n) = memchr(b'<', rest) else { break };
            out.extend_from_slice(&decode(&rest[..n], false));
            self.at += n;
            let rest = &rest[n..];
            if let Some(n) = not_a_tag(rest) {
                if rest.starts_with(b"<![CDATA[") && n >= 12 {
                    out.extend_from_slice(&lines(&rest[9..n - 3]));
                }
                self.at += n;
                continue;
            }
            match self.next() {
                Some(Tag::Close { depth: now }) if now <= depth => break,
                None => break,
                _ => {}
            }
        }
        out
    }
}

/// CDATA's line ends as one '\n', nothing else touched.
fn lines(b: &[u8]) -> Cow<'_, [u8]> {
    if memchr(b'\r', b).is_none() {
        return Cow::Borrowed(b);
    }
    let mut out = Vec::with_capacity(b.len());
    for (i, &c) in b.iter().enumerate() {
        if c != b'\r' {
            out.push(c);
        } else if b.get(i + 1) != Some(&b'\n') {
            out.push(b'\n');
        }
    }
    Cow::Owned(out)
}

/// The length of a comment, CDATA or instruction at the start of `b` (all of `b` when it has no end); None for a tag.
fn not_a_tag(b: &[u8]) -> Option<usize> {
    let end: &[u8] = if b.starts_with(b"<!--") {
        b"-->"
    } else if b.starts_with(b"<![CDATA[") {
        b"]]>"
    } else if b.starts_with(b"<?") {
        b"?>"
    } else {
        return None;
    };
    Some(memmem::find(b, end).map_or(b.len(), |i| i + end.len()))
}

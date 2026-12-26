//! The door to Kotlin (RustGuide). Bytes only, through direct buffers: the one thing asked of Java is where they are.

use crate::Reader;
use std::ffi::c_void;
use std::panic::{catch_unwind, AssertUnwindSafe};

type Env = *mut *const [*const c_void; 235];
type Object = *mut c_void;

/// GetDirectBufferAddress's place among JNI's functions, fixed since Java 1.4.
const DIRECT_BUFFER_ADDRESS: usize = 230;

const ENDED_EARLY: i32 = -1;
const NOT_XML: i32 = -2;
const TOO_LONG: i32 = -3;
const BUG: i32 = -9;

/// # Safety
/// `env` is the calling thread's, and `buffer` a direct buffer of at least `len` bytes that Kotlin holds on to and leaves
/// alone until the call returns.
unsafe fn bytes<'a>(env: Env, buffer: Object, len: i32) -> &'a mut [u8] {
    let address: extern "system" fn(Env, Object) -> *mut u8 = std::mem::transmute((**env)[DIRECT_BUFFER_ADDRESS]);
    let at = address(env, buffer);
    if at.is_null() || len <= 0 {
        return &mut [];
    }
    std::slice::from_raw_parts_mut(at, len as usize)
}

fn code(e: crate::GuideError) -> i32 {
    match e {
        crate::GuideError::EndedEarly => ENDED_EARLY,
        crate::GuideError::NotXml => NOT_XML,
        crate::GuideError::TooLong => TOO_LONG,
    }
}

/// The channels wanted: until (i64), then for each its key (u32 length, bytes) and since when (i64), little-endian.
fn asked(mut b: &[u8]) -> Option<Reader> {
    fn long(b: &mut &[u8]) -> Option<i64> {
        let (n, rest) = b.split_first_chunk::<8>()?;
        *b = rest;
        Some(i64::from_le_bytes(*n))
    }
    let until = long(&mut b)?;
    let mut channels = Vec::new();
    while let Some((n, rest)) = b.split_first_chunk::<4>() {
        let n = u32::from_le_bytes(*n) as usize;
        let key = rest.get(..n)?.to_vec();
        b = &rest[n..];
        channels.push((key, long(&mut b)?));
    }
    Some(Reader::new(channels, until))
}

/// A reader (0: what was asked didn't make sense).
///
/// # Safety
/// Called by the JVM; see [bytes].
#[no_mangle]
pub unsafe extern "system" fn Java_com_glasslauncher_tv_live_RustGuide_open(env: Env, _: Object, buffer: Object, len: i32) -> i64 {
    let given = bytes(env, buffer, len);
    match catch_unwind(AssertUnwindSafe(|| asked(given))) {
        Ok(Some(r)) => Box::into_raw(Box::new(r)) as usize as i64,
        _ => 0,
    }
}

/// The next `len` bytes of the file; with 0, its end. 0, or what's wrong.
///
/// # Safety
/// `reader` is from open and not closed, and used by one thread at a time; see also [bytes].
#[no_mangle]
pub unsafe extern "system" fn Java_com_glasslauncher_tv_live_RustGuide_feed(env: Env, _: Object, reader: i64, buffer: Object, len: i32) -> i32 {
    let reader = &mut *(reader as usize as *mut Reader);
    let piece = bytes(env, buffer, len);
    catch_unwind(AssertUnwindSafe(|| if len > 0 { reader.feed(piece) } else { reader.finish() }))
        .map_or(BUG, |r| r.map_or_else(code, |()| 0))
}

/// Records into the buffer: how many bytes, 0 for none left, or minus the room the next one needs.
///
/// # Safety
/// As feed's.
#[no_mangle]
pub unsafe extern "system" fn Java_com_glasslauncher_tv_live_RustGuide_take(env: Env, _: Object, reader: i64, buffer: Object, len: i32) -> i32 {
    let reader = &mut *(reader as usize as *mut Reader);
    let into = bytes(env, buffer, len);
    catch_unwind(AssertUnwindSafe(|| reader.take(into)))
        .map_or(0, |r| r.map_or_else(|need| -(need as i32), |n| n as i32))
}

/// # Safety
/// `reader` is from open, and not used after this.
#[no_mangle]
pub unsafe extern "system" fn Java_com_glasslauncher_tv_live_RustGuide_close(_: Env, _: Object, reader: i64) {
    if reader != 0 {
        drop(Box::from_raw(reader as usize as *mut Reader));
    }
}

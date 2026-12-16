//! Catur Float — inti cepat dalam Rust (JNI): vision papan/bidak, konversi piksel, bot Geometry Dash.

pub mod chess;
pub mod pixels;
pub mod vision;

use jni::objects::{JBooleanArray, JByteArray, JByteBuffer, JCharArray, JClass, JIntArray, JObject, JString, ReleaseMode};
use jni::sys::{jboolean, jint, jobject, jstring};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};

const VERSION: jint = 1;

fn dbuf<'a>(env: &mut JNIEnv, b: &JByteBuffer) -> Option<&'a [u8]> {
    let p = env.get_direct_buffer_address(b).ok()?;
    let n = env.get_direct_buffer_capacity(b).ok()?;
    if p.is_null() {
        return None;
    }
    // aman: buffer milik ImageReader tetap hidup selama Image belum ditutup (dijaga pemanggil)
    Some(unsafe { std::slice::from_raw_parts(p as *const u8, n) })
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nVersion(_env: JNIEnv, _c: JClass) -> jint {
    VERSION
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nInit(env: JNIEnv, _c: JClass, model: JByteArray) -> jboolean {
    let r = catch_unwind(AssertUnwindSafe(|| {
        let bytes = env.convert_byte_array(&model).ok()?;
        Some(vision::init(&bytes))
    }));
    matches!(r, Ok(Some(true))) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nDetect(mut env: JNIEnv, _c: JClass, gray: JIntArray, w: jint, h: jint) -> jobject {
    // Ok(Some(Some(b))) papan ketemu; Ok(Some(None)) tidak ada papan (array kosong); selain itu error (null -> pakai Java)
    let res = catch_unwind(AssertUnwindSafe(|| {
        let el = unsafe { env.get_array_elements_critical(&gray, ReleaseMode::NoCopyBack) }.ok()?;
        let g = unsafe { std::slice::from_raw_parts(el.as_ptr() as *const i32, el.len()) };
        Some(vision::detect(g, w as usize, h as usize))
    }));
    let vals: Vec<f32> = match res {
        Ok(Some(Some(b))) => vec![b.x, b.y, b.s],
        Ok(Some(None)) => vec![],
        _ => return std::ptr::null_mut(),
    };
    match env.new_float_array(vals.len() as i32) {
        Ok(arr) => {
            if !vals.is_empty() {
                let _ = env.set_float_array_region(&arr, 0, &vals);
            }
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nPresent(mut env: JNIEnv, _c: JClass, gray: JIntArray, w: jint, h: jint, x: f32, y: f32, s: f32) -> jboolean {
    let res = catch_unwind(AssertUnwindSafe(|| {
        let el = unsafe { env.get_array_elements_critical(&gray, ReleaseMode::NoCopyBack) }.ok()?;
        let g = unsafe { std::slice::from_raw_parts(el.as_ptr() as *const i32, el.len()) };
        Some(vision::present(g, w as usize, h as usize, vision::Board { x, y, s }))
    }));
    matches!(res, Ok(Some(true))) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nRead(
    mut env: JNIEnv, _c: JClass, gray: JIntArray, w: jint, h: jint, x: f32, y: f32, s: f32, mask: JBooleanArray, prev: JCharArray,
) -> jobject {
    // argumen kecil dibaca dulu (tidak boleh memanggil JNI saat array dikunci)
    let mut mk = [0u8; 64];
    let mut has_mask = false;
    if !mask.is_null() {
        has_mask = env.get_boolean_array_region(&mask, 0, &mut mk).is_ok();
    }
    let mut pv = [0u16; 64];
    let mut has_prev = false;
    if !prev.is_null() {
        has_prev = env.get_char_array_region(&prev, 0, &mut pv).is_ok();
    }
    let mkb: [bool; 64] = std::array::from_fn(|i| mk[i] != 0);
    let res = catch_unwind(AssertUnwindSafe(|| {
        let el = unsafe { env.get_array_elements_critical(&gray, ReleaseMode::NoCopyBack) }.ok()?;
        let g = unsafe { std::slice::from_raw_parts(el.as_ptr() as *const i32, el.len()) };
        vision::read(g, w as usize, h as usize, vision::Board { x, y, s }, if has_mask { Some(&mkb) } else { None }, if has_prev { Some(&pv) } else { None })
    }));
    match res {
        Ok(Some(out)) => match env.new_char_array(64) {
            Ok(arr) => {
                let _ = env.set_char_array_region(&arr, 0, &out);
                arr.into_raw()
            }
            Err(_) => std::ptr::null_mut(),
        },
        _ => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nGray(
    mut env: JNIEnv, _c: JClass, buf: JByteBuffer, rs: jint, ps: jint, iw: jint, ih: jint, x0: jint, y0: jint, w: jint, h: jint, out: JIntArray,
) -> jboolean {
    let Some(b) = dbuf(&mut env, &buf) else { return 0 };
    if rs <= 0 || ps <= 0 || iw <= 0 || ih <= 0 || x0 < 0 || y0 < 0 || w <= 0 || h <= 0 {
        return 0;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let mut el = unsafe { env.get_array_elements_critical(&out, ReleaseMode::CopyBack) }.ok()?;
        let dst = unsafe { std::slice::from_raw_parts_mut(el.as_mut_ptr(), el.len()) };
        Some(pixels::gray_region(b, rs as usize, ps as usize, iw as usize, ih as usize, x0 as usize, y0 as usize, w as usize, h as usize, dst))
    }));
    matches!(res, Ok(Some(true))) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nGdRatio(
    mut env: JNIEnv, _c: JClass, buf: JByteBuffer, rs: jint, ps: jint, w: jint, h: jint, x0: jint, x1: jint, y0: jint, y1: jint, by0: jint, by1: jint,
) -> jint {
    let Some(b) = dbuf(&mut env, &buf) else { return -1 };
    if rs <= 0 || ps <= 0 || w <= 0 || h <= 0 || x0 < 0 || y0 < 0 || by0 < 0 {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        pixels::gd_ratio(b, rs as usize, ps as usize, w as usize, h as usize, x0 as usize, x1 as usize, y0 as usize, y1 as usize, by0 as usize, by1 as usize)
    }))
    .unwrap_or(-1)
}


// ---------- Aturan catur (papan = String 64 karakter, baris demi baris, huruf besar = putih) ----------

fn jgrid(env: &mut JNIEnv, s: &JString) -> Option<chess::Grid> {
    if s.is_null() {
        return None;
    }
    let st: String = env.get_string(s).ok()?.into();
    chess::parse(&st)
}

fn jret(env: &mut JNIEnv, s: Option<String>) -> jstring {
    match s {
        Some(v) => env.new_string(v).map(|j| j.into_raw()).unwrap_or(std::ptr::null_mut()),
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nWhiteAtBottom(mut env: JNIEnv, _c: JClass, g: JString) -> jboolean {
    jgrid(&mut env, &g).map(|x| chess::white_at_bottom(&x)).unwrap_or(true) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nRotate(mut env: JNIEnv, _c: JClass, g: JString) -> jstring {
    let r = jgrid(&mut env, &g).map(|x| chess::to_string(&chess::rotate(&x)));
    jret(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nInCheck(mut env: JNIEnv, _c: JClass, g: JString, white: jboolean) -> jboolean {
    jgrid(&mut env, &g).map(|x| chess::in_check(&x, white != 0)).unwrap_or(false) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nProblem(mut env: JNIEnv, _c: JClass, g: JString) -> jstring {
    let r = match jgrid(&mut env, &g) {
        Some(x) => chess::problem(&x),
        None => Some("papan tidak valid".to_string()),
    };
    jret(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nFen(mut env: JNIEnv, _c: JClass, g: JString) -> jstring {
    let r = jgrid(&mut env, &g).map(|x| chess::fen(&x));
    jret(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nCastling(mut env: JNIEnv, _c: JClass, g: JString) -> jstring {
    let r = jgrid(&mut env, &g).map(|x| chess::castling(&x));
    jret(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nSnap(mut env: JNIEnv, _c: JClass, prev: JString, read: JString) -> jstring {
    let p = jgrid(&mut env, &prev);
    let r = jgrid(&mut env, &read).map(|rd| chess::to_string(&chess::snap(p.as_ref(), &rd)));
    jret(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nApplyUci(mut env: JNIEnv, _c: JClass, g: JString, uci: JString) -> jstring {
    let r = (|| {
        let grid = jgrid(&mut env, &g)?;
        let u: String = env.get_string(&uci).ok()?.into();
        chess::apply_uci(&grid, &u).map(|n| chess::to_string(&n))
    })();
    jret(&mut env, r)
}

#[allow(dead_code)]
fn _unused(_: JObject) {}

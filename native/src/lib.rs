//! Catur Float — inti cepat dalam Rust (JNI): vision papan/bidak, konversi piksel, penggambar penanda.

pub mod chess;
pub mod hints;
pub mod liquid;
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



// ---------- Penanda langkah & latar liquid ----------

/// cfg = [bentuk, skala%, opacity%, modeWarna, c0, c1, c2, tampilPersen, persenIkutWarna, warnaPersen]
/// mv = per hint 6 float: x1, y1, x2, y2 (koordinat papan 0..8), persen (<0 tanpa label), peringkat.
#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nRenderHints(
    mut env: JNIEnv, _c: JClass, out: JIntArray, size: jint, cfg: JIntArray, mv: jni::objects::JFloatArray,
) -> jboolean {
    if size < 8 {
        return 0;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let mut c = [0i32; 10];
        env.get_int_array_region(&cfg, 0, &mut c).ok()?;
        let n = env.get_array_length(&mv).ok()? as usize / 6;
        let mut f = vec![0f32; n * 6];
        env.get_float_array_region(&mv, 0, &mut f).ok()?;
        let p = hints::Params {
            shape: c[0],
            scale: (c[1] as f32 / 100.0).clamp(0.3, 2.0),
            opacity: (c[2] as f32 / 100.0).clamp(0.0, 1.0),
            color_mode: c[3],
            colors: [c[4] as u32, c[5] as u32, c[6] as u32],
            show_pct: c[7] != 0,
            pct_follow: c[8] != 0,
            pct_color: c[9] as u32,
        };
        let hs: Vec<hints::Hint> = f
            .chunks_exact(6)
            .map(|k| hints::Hint { x1: k[0], y1: k[1], x2: k[2], y2: k[3], pct: k[4] as i32, rank: (k[5] as usize).min(2) })
            .collect();
        let sz = size as usize;
        let mut buf = vec![0u32; sz * sz];
        hints::render(&mut buf, sz, &p, &hs);
        let as_i: Vec<i32> = buf.iter().map(|&v| v as i32).collect();
        env.set_int_array_region(&out, 0, &as_i).ok()?;
        Some(())
    }));
    matches!(res, Ok(Some(()))) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_catur_overlay_Native_nLiquid(mut env: JNIEnv, _c: JClass, out: JIntArray, w: jint, h: jint, t: f32) -> jboolean {
    if w <= 0 || h <= 0 {
        return 0;
    }
    let res = catch_unwind(AssertUnwindSafe(|| {
        let (w, h) = (w as usize, h as usize);
        let mut buf = vec![0u32; w * h];
        liquid::render(&mut buf, w, h, t);
        let as_i: Vec<i32> = buf.iter().map(|&v| v as i32).collect();
        env.set_int_array_region(&out, 0, &as_i).ok()?;
        Some(())
    }));
    matches!(res, Ok(Some(()))) as jboolean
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

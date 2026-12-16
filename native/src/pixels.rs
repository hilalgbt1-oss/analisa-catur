//! Konversi piksel dari buffer RGBA langsung (tanpa Bitmap) + analisis zona bot Geometry Dash.

#[inline(always)]
fn luma(p: &[u8]) -> i32 {
    (p[0] as i32 * 30 + p[1] as i32 * 59 + p[2] as i32 * 11) / 100
}

/// Isi `out` (w*h) dengan kecerahan area (x0,y0,w,h) dari buffer. false jika di luar batas.
pub fn gray_region(buf: &[u8], rs: usize, ps: usize, img_w: usize, img_h: usize, x0: usize, y0: usize, w: usize, h: usize, out: &mut [i32]) -> bool {
    if ps < 3 || w == 0 || h == 0 || out.len() < w * h || x0 + w > img_w || y0 + h > img_h {
        return false;
    }
    let last = (y0 + h - 1) * rs + (x0 + w - 1) * ps + 2;
    if last >= buf.len() {
        return false;
    }
    for y in 0..h {
        let start = (y0 + y) * rs + x0 * ps;
        let row = &buf[start..start + (w - 1) * ps + 3];
        let dst = &mut out[y * w..y * w + w];
        if ps == 4 {
            for (x, d) in dst.iter_mut().enumerate() {
                *d = luma(&row[x * 4..x * 4 + 3]);
            }
        } else {
            for (x, d) in dst.iter_mut().enumerate() {
                *d = luma(&row[x * ps..x * ps + 3]);
            }
        }
    }
    true
}



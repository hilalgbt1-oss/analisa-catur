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

/// Rasio piksel gelap di zona (x0..x1, y0..y1) terhadap latar (median kecerahan baris by0..by1). Hasil x10000; -1 bila gagal.
pub fn gd_ratio(buf: &[u8], rs: usize, ps: usize, w: usize, h: usize, x0: usize, x1: usize, y0: usize, y1: usize, by0: usize, by1: usize) -> i32 {
    if ps < 3 || x1 <= x0 || y1 <= y0 || x1 > w || y1 > h || by1 > h || by1 <= by0 {
        return -1;
    }
    let max_y = y1.max(by1);
    if (max_y - 1) * rs + (x1 - 1) * ps + 2 >= buf.len() {
        return -1;
    }
    let mut samples: Vec<i32> = Vec::with_capacity(4096);
    let mut y = by0;
    while y < by1 && samples.len() < 4096 {
        let mut x = x0;
        while x < x1 && samples.len() < 4096 {
            let i = y * rs + x * ps;
            samples.push(luma(&buf[i..i + 3]));
            x += 1;
        }
        y += 2;
    }
    samples.sort_unstable();
    let base = if samples.is_empty() { 128 } else { samples[samples.len() / 2] };
    let thr = base as f32 * 0.45;
    let mut dark = 0i64;
    let mut tot = 0i64;
    for y in y0..y1 {
        for x in x0..x1 {
            let i = y * rs + x * ps;
            let l = luma(&buf[i..i + 3]);
            if (l as f32) < thr && l < 100 {
                dark += 1;
            }
            tot += 1;
        }
    }
    if tot == 0 {
        return 0;
    }
    (dark * 10000 / tot) as i32
}

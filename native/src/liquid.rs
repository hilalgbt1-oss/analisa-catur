//! Latar "liquid": medan bola-bola cair yang bergerak pelan, dihitung di Rust pada resolusi rendah
//! lalu diperbesar oleh Android dengan filter halus. Keluaran ARGB opak.

#[derive(Clone, Copy)]
struct Blob {
    fx: f32,
    fy: f32,
    px: f32,
    py: f32,
    r: f32,
    col: [f32; 3],
}

const BLOBS: [Blob; 5] = [
    Blob { fx: 0.11, fy: 0.07, px: 0.0, py: 1.3, r: 0.46, col: [38.0, 92.0, 255.0] },
    Blob { fx: 0.08, fy: 0.13, px: 2.1, py: 0.4, r: 0.40, col: [122.0, 64.0, 255.0] },
    Blob { fx: 0.14, fy: 0.09, px: 4.0, py: 2.6, r: 0.34, col: [30.0, 190.0, 255.0] },
    Blob { fx: 0.07, fy: 0.10, px: 1.0, py: 5.0, r: 0.38, col: [24.0, 60.0, 200.0] },
    Blob { fx: 0.12, fy: 0.06, px: 3.3, py: 3.9, r: 0.28, col: [90.0, 140.0, 255.0] },
];

#[inline]
fn hash(x: u32, y: u32) -> f32 {
    let mut h = x.wrapping_mul(374761393).wrapping_add(y.wrapping_mul(668265263));
    h = (h ^ (h >> 13)).wrapping_mul(1274126177);
    ((h ^ (h >> 16)) & 0xFFFF) as f32 / 65535.0
}

/// t = detik. Kecerahan dijaga rendah supaya teks putih tetap terbaca.
pub fn render(out: &mut [u32], w: usize, h: usize, t: f32) {
    if w == 0 || h == 0 || out.len() < w * h {
        return;
    }
    let aspect = h as f32 / w as f32;
    let mut pos = [(0.0f32, 0.0f32); 5];
    for (i, b) in BLOBS.iter().enumerate() {
        pos[i] = (
            0.5 + 0.42 * (t * b.fx * std::f32::consts::TAU + b.px).sin(),
            aspect * (0.5 + 0.46 * (t * b.fy * std::f32::consts::TAU + b.py).cos()),
        );
    }
    for y in 0..h {
        let ny = y as f32 / w as f32;
        for x in 0..w {
            let nx = x as f32 / w as f32;
            // dasar: biru-tinta gelap, sedikit lebih terang ke bawah
            let g = y as f32 / h as f32;
            let mut r = 4.0 + 6.0 * g;
            let mut gg = 8.0 + 10.0 * g;
            let mut b = 24.0 + 22.0 * g;
            let mut field = 0.0f32;
            for (i, bl) in BLOBS.iter().enumerate() {
                let dx = nx - pos[i].0;
                let dy = ny - pos[i].1;
                let d2 = dx * dx + dy * dy;
                let k = bl.r * bl.r / (d2 + bl.r * bl.r * 0.35);
                let k = (k - 0.35).max(0.0);
                field += k;
                let wgt = k * 0.55;
                r += bl.col[0] * wgt;
                gg += bl.col[1] * wgt;
                b += bl.col[2] * wgt;
            }
            // tepi cair: pita terang tipis di sekitar batas medan
            let rim = (1.0 - ((field - 0.55).abs() * 7.0)).max(0.0);
            let lift = rim * rim * 26.0;
            r += lift * 0.6;
            gg += lift * 0.8;
            b += lift;
            let n = (hash(x as u32, y as u32) - 0.5) * 2.2; // dither anti-banding
            let c = |v: f32| (v + n).clamp(0.0, 255.0) as u32;
            out[y * w + x] = 0xFF00_0000 | (c(r.min(150.0)) << 16) | (c(gg.min(170.0)) << 8) | c(b.min(255.0));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn opaque_and_dark_enough() {
        let (w, h) = (90, 160);
        let mut buf = vec![0u32; w * h];
        render(&mut buf, w, h, 3.7);
        assert!(buf.iter().all(|&p| p >> 24 == 0xFF));
        let lum: f32 = buf.iter().map(|&p| ((p >> 16) & 255) as f32 * 0.3 + ((p >> 8) & 255) as f32 * 0.6 + (p & 255) as f32 * 0.1).sum::<f32>() / buf.len() as f32;
        assert!(lum < 90.0, "terlalu terang: {lum}");
        let mut b2 = vec![0u32; w * h];
        render(&mut b2, w, h, 9.0);
        assert!(buf != b2, "harus bergerak");
    }
    #[test]
    fn dump() {
        if std::env::var("HINT_DUMP").is_err() { return; }
        let (w, h) = (270, 480);
        let mut buf = vec![0u32; w * h];
        render(&mut buf, w, h, 5.0);
        let mut f = format!("P6\n{w} {h}\n255\n").into_bytes();
        for p in buf { f.extend([((p >> 16) & 255) as u8, ((p >> 8) & 255) as u8, (p & 255) as u8]); }
        std::fs::write("/tmp/liquid.ppm", f).unwrap();
    }
}

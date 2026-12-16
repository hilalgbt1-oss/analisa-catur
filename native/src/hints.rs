//! Penggambar penanda langkah (panah, kotak, lingkaran) + label persen.
//! Semua digambar di Rust dengan jarak bertanda (SDF) dan anti-alias, jadi pratinjau di aplikasi
//! dan hint di atas papan identik. Koordinat papan 0..8 (pusat petak = n + 0.5), keluaran ARGB lurus (tidak premultiply).

pub const SHAPE_STRAIGHT: i32 = 0;
pub const SHAPE_CURVED: i32 = 1;
pub const SHAPE_SLIM: i32 = 2;
pub const SHAPE_BOLD: i32 = 3;
pub const SHAPE_BOX: i32 = 4;
pub const SHAPE_TINT: i32 = 5;
pub const SHAPE_RING: i32 = 6;

#[derive(Clone, Copy, Debug)]
pub struct Params {
    pub shape: i32,
    pub scale: f32,   // 0.5 .. 1.5
    pub opacity: f32, // 0 .. 1
    pub color_mode: i32, // 0 per peringkat, 1 satu warna (colors[0]), 2 pelangi
    pub colors: [u32; 3], // ARGB
    pub show_pct: bool,
    pub pct_follow: bool,
    pub pct_color: u32,
}

#[derive(Clone, Copy, Debug)]
pub struct Hint {
    pub x1: f32,
    pub y1: f32,
    pub x2: f32,
    pub y2: f32,
    pub pct: i32, // <0 = tanpa label
    pub rank: usize, // 0 terbaik
}

const RAINBOW: [[f32; 3]; 7] = [
    [255., 60., 60.],
    [255., 150., 20.],
    [255., 230., 0.],
    [0., 220., 100.],
    [0., 200., 255.],
    [60., 110., 255.],
    [190., 80., 255.],
];

type V2 = (f32, f32);

#[inline]
fn rgb(c: u32) -> [f32; 3] {
    [((c >> 16) & 255) as f32, ((c >> 8) & 255) as f32, (c & 255) as f32]
}
#[inline]
fn alpha_of(c: u32) -> f32 {
    (c >> 24) as f32 / 255.0
}
#[inline]
fn cov(d: f32) -> f32 {
    (0.5 - d).clamp(0.0, 1.0)
}

fn seg_dist(p: V2, a: V2, b: V2) -> f32 {
    let (pax, pay) = (p.0 - a.0, p.1 - a.1);
    let (bax, bay) = (b.0 - a.0, b.1 - a.1);
    let l2 = bax * bax + bay * bay;
    let h = if l2 > 1e-9 { ((pax * bax + pay * bay) / l2).clamp(0.0, 1.0) } else { 0.0 };
    ((pax - bax * h).powi(2) + (pay - bay * h).powi(2)).sqrt()
}

fn poly_dist(p: V2, pts: &[V2]) -> f32 {
    let mut d = f32::MAX;
    for w in pts.windows(2) {
        d = d.min(seg_dist(p, w[0], w[1]));
    }
    d
}

/// Jarak bertanda ke segitiga (negatif = di dalam).
fn tri_sd(p: V2, a: V2, b: V2, c: V2) -> f32 {
    let e = [(b.0 - a.0, b.1 - a.1), (c.0 - b.0, c.1 - b.1), (a.0 - c.0, a.1 - c.1)];
    let v = [(p.0 - a.0, p.1 - a.1), (p.0 - b.0, p.1 - b.1), (p.0 - c.0, p.1 - c.1)];
    let mut dmin = f32::MAX;
    for i in 0..3 {
        let l2 = e[i].0 * e[i].0 + e[i].1 * e[i].1;
        let t = ((v[i].0 * e[i].0 + v[i].1 * e[i].1) / l2).clamp(0.0, 1.0);
        let q = (v[i].0 - e[i].0 * t, v[i].1 - e[i].1 * t);
        dmin = dmin.min((q.0 * q.0 + q.1 * q.1).sqrt());
    }
    let s = (e[0].0 * e[2].1 - e[0].1 * e[2].0).signum();
    let cr = [
        s * (v[0].0 * e[0].1 - v[0].1 * e[0].0),
        s * (v[1].0 * e[1].1 - v[1].1 * e[1].0),
        s * (v[2].0 * e[2].1 - v[2].1 * e[2].0),
    ];
    // di dalam bila ketiga tanda sama
    let inside = (cr[0] >= 0.0 && cr[1] >= 0.0 && cr[2] >= 0.0) || (cr[0] <= 0.0 && cr[1] <= 0.0 && cr[2] <= 0.0);
    if inside { -dmin } else { dmin }
}

fn rbox_sd(p: V2, c: V2, hw: f32, hh: f32, r: f32) -> f32 {
    let qx = (p.0 - c.0).abs() - hw + r;
    let qy = (p.1 - c.1).abs() - hh + r;
    let ox = qx.max(0.0);
    let oy = qy.max(0.0);
    (ox * ox + oy * oy).sqrt() + qx.max(qy).min(0.0) - r
}

struct Canvas<'a> {
    // piksel premultiply (r,g,b,a) 0..1
    px: Vec<[f32; 4]>,
    size: usize,
    _o: std::marker::PhantomData<&'a ()>,
}

impl<'a> Canvas<'a> {
    fn new(size: usize) -> Self {
        Canvas { px: vec![[0.0; 4]; size * size], size, _o: std::marker::PhantomData }
    }

    #[inline]
    fn blend(&mut self, x: usize, y: usize, col: [f32; 3], a: f32) {
        if a <= 0.0 {
            return;
        }
        let p = &mut self.px[y * self.size + x];
        let k = 1.0 - a;
        p[0] = col[0] / 255.0 * a + p[0] * k;
        p[1] = col[1] / 255.0 * a + p[1] * k;
        p[2] = col[2] / 255.0 * a + p[2] * k;
        p[3] = a + p[3] * k;
    }

    /// Isi area bbox dengan fungsi (jarak bertanda, warna) -> menggambar.
    fn fill<F: Fn(V2) -> (f32, [f32; 3], f32)>(&mut self, bb: (f32, f32, f32, f32), f: F) {
        let s = self.size as f32;
        let x0 = (bb.0.floor() - 1.0).max(0.0) as usize;
        let y0 = (bb.1.floor() - 1.0).max(0.0) as usize;
        let x1 = ((bb.2.ceil() + 1.0).min(s)) as usize;
        let y1 = ((bb.3.ceil() + 1.0).min(s)) as usize;
        for y in y0..y1 {
            for x in x0..x1 {
                let (d, col, a) = f((x as f32 + 0.5, y as f32 + 0.5));
                let c = cov(d) * a;
                if c > 0.0 {
                    self.blend(x, y, col, c);
                }
            }
        }
    }

    fn into_argb(self, out: &mut [u32]) {
        for (o, p) in out.iter_mut().zip(self.px.iter()) {
            let a = p[3];
            if a <= 0.001 {
                *o = 0;
                continue;
            }
            let r = (p[0] / a * 255.0).round().clamp(0.0, 255.0) as u32;
            let g = (p[1] / a * 255.0).round().clamp(0.0, 255.0) as u32;
            let b = (p[2] / a * 255.0).round().clamp(0.0, 255.0) as u32;
            let al = (a * 255.0).round().clamp(0.0, 255.0) as u32;
            *o = (al << 24) | (r << 16) | (g << 8) | b;
        }
    }
}

fn hint_color(p: &Params, rank: usize, t: f32) -> [f32; 3] {
    match p.color_mode {
        1 => rgb(p.colors[0]),
        2 => {
            let t = t.clamp(0.0, 1.0) * 6.0;
            let i = (t.floor() as usize).min(5);
            let f = t - i as f32;
            let (a, b) = (RAINBOW[i], RAINBOW[i + 1]);
            [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f]
        }
        _ => rgb(p.colors[rank.min(2)]),
    }
}

fn bbox(pts: &[V2], pad: f32) -> (f32, f32, f32, f32) {
    let mut b = (f32::MAX, f32::MAX, f32::MIN, f32::MIN);
    for &(x, y) in pts {
        b.0 = b.0.min(x - pad);
        b.1 = b.1.min(y - pad);
        b.2 = b.2.max(x + pad);
        b.3 = b.3.max(y + pad);
    }
    b
}

fn rank_base_alpha(p: &Params, rank: usize) -> f32 {
    let a = if p.color_mode == 0 { alpha_of(p.colors[rank.min(2)]) } else { alpha_of(p.colors[0]) };
    (p.opacity * if a <= 0.0 { 1.0 } else { a }).clamp(0.0, 1.0)
}

const OUTLINE: [f32; 3] = [6.0, 10.0, 24.0];

fn draw_arrow(cv: &mut Canvas, p: &Params, h: &Hint, sq: f32) {
    let sc = p.scale;
    let a = (h.x1 * sq, h.y1 * sq);
    let b = (h.x2 * sq, h.y2 * sq);
    let (dx, dy) = (b.0 - a.0, b.1 - a.1);
    let len = (dx * dx + dy * dy).sqrt();
    if len < 1.0 {
        return;
    }
    let (ux, uy) = (dx / len, dy / len);
    let op = rank_base_alpha(p, h.rank);
    let rk = h.rank as f32;
    let (sw, hl, hw, curved) = match p.shape {
        SHAPE_CURVED => (sq * (0.19 - 0.03 * rk) * sc, sq * 0.52 * sc, sq * 0.3 * sc, true),
        SHAPE_SLIM => (sq * 0.075 * sc, sq * 0.34 * sc, sq * 0.17 * sc, false),
        SHAPE_BOLD => (sq * (0.36 - 0.04 * rk) * sc, sq * 0.62 * sc, sq * 0.46 * sc, false),
        _ => (sq * (0.2 - 0.035 * rk) * sc, sq * 0.5 * sc, sq * 0.3 * sc, false),
    };
    let hl = hl.min(len * 0.7);
    // titik sumbu
    let start_off = sq * 0.18;
    let (axis, tip_dir): (Vec<V2>, V2) = if curved {
        // lengkung kuadratik; bengkok ke kiri arah gerak, lebih kuat untuk langkah kuda
        let (dxs, dys) = (dx / sq, dy / sq);
        let knight = (dxs.abs() - 1.0).abs() < 0.2 && (dys.abs() - 2.0).abs() < 0.2 || (dxs.abs() - 2.0).abs() < 0.2 && (dys.abs() - 1.0).abs() < 0.2;
        let bend = len * if knight { 0.34 } else { 0.22 };
        let ctrl = ((a.0 + b.0) * 0.5 + uy * bend, (a.1 + b.1) * 0.5 - ux * bend);
        // tangen di ujung = b - ctrl; kepala berpangkal di titik kurva yang berjarak hl dari b
        let mut pts: Vec<V2> = Vec::new();
        let n = 28;
        let q = |t: f32| -> V2 {
            let u = 1.0 - t;
            (u * u * a.0 + 2.0 * u * t * ctrl.0 + t * t * b.0, u * u * a.1 + 2.0 * u * t * ctrl.1 + t * t * b.1)
        };
        let mut tend = 1.0;
        for i in (0..=n).rev() {
            let t = i as f32 / n as f32;
            let pt = q(t);
            if ((pt.0 - b.0).powi(2) + (pt.1 - b.1).powi(2)).sqrt() >= hl {
                tend = t;
                break;
            }
        }
        let mut t0 = 0.0;
        for i in 0..=n {
            let t = i as f32 / n as f32;
            let pt = q(t);
            if ((pt.0 - a.0).powi(2) + (pt.1 - a.1).powi(2)).sqrt() >= start_off {
                t0 = t;
                break;
            }
        }
        for i in 0..=n {
            let t = t0 + (tend - t0) * i as f32 / n as f32;
            pts.push(q(t));
        }
        let base = *pts.last().unwrap();
        let tl = ((b.0 - base.0).powi(2) + (b.1 - base.1).powi(2)).sqrt().max(1e-3);
        (pts, ((b.0 - base.0) / tl, (b.1 - base.1) / tl))
    } else {
        let s = (a.0 + ux * start_off, a.1 + uy * start_off);
        let e = (b.0 - ux * hl, b.1 - uy * hl);
        (vec![s, e], (ux, uy))
    };
    let base = *axis.last().unwrap();
    let tip = (b.0 + tip_dir.0 * sq * 0.02, b.1 + tip_dir.1 * sq * 0.02);
    let (nx, ny) = (-tip_dir.1, tip_dir.0);
    let hb1 = (base.0 + nx * hw, base.1 + ny * hw);
    let hb2 = (base.0 - nx * hw, base.1 - ny * hw);
    let mut allp = axis.clone();
    allp.extend([tip, hb1, hb2]);
    let bb = bbox(&allp, sw + sq * 0.12);
    let ol = sq * 0.05;
    let (ax0, ay0, ax1, ay1) = (a.0, a.1, b.0, b.1);
    let p2 = *p;
    let rank = h.rank;
    let shape = |q: V2| -> f32 {
        let ds = poly_dist(q, &axis) - sw * 0.5;
        let dh = tri_sd(q, tip, hb1, hb2);
        ds.min(dh)
    };
    // garis tepi gelap
    cv.fill(bb, |q| (shape(q) - ol, OUTLINE, 0.55 * op));
    cv.fill(bb, |q| {
        let t = ((q.0 - ax0) * (ax1 - ax0) + (q.1 - ay0) * (ay1 - ay0)) / (len * len);
        (shape(q), hint_color(&p2, rank, t), op)
    });
}

fn square_center(x: f32, y: f32, sq: f32) -> V2 {
    (x.floor() * sq + sq * 0.5, y.floor() * sq + sq * 0.5)
}

fn draw_squares(cv: &mut Canvas, p: &Params, h: &Hint, sq: f32) {
    let sc = p.scale;
    let op = rank_base_alpha(p, h.rank);
    let from = square_center(h.x1, h.y1, sq);
    let to = square_center(h.x2, h.y2, sq);
    let p2 = *p;
    let rank = h.rank;
    let (ax0, ay0) = (h.x1 * sq, h.y1 * sq);
    let (ax1, ay1) = (h.x2 * sq, h.y2 * sq);
    let l2 = ((ax1 - ax0).powi(2) + (ay1 - ay0).powi(2)).max(1.0);
    let hw = sq * 0.5 - sq * 0.05 * sc.min(1.0);
    let rr = sq * 0.13;
    let stroke = sq * 0.07 * sc;
    let tint = p.shape == SHAPE_TINT;
    for (i, c) in [from, to].iter().enumerate() {
        let c = *c;
        let bb = (c.0 - sq, c.1 - sq, c.0 + sq, c.1 + sq);
        let col_at = move |q: V2| hint_color(&p2, rank, ((q.0 - ax0) * (ax1 - ax0) + (q.1 - ay0) * (ay1 - ay0)) / l2);
        let dist = |q: V2| rbox_sd(q, c, hw, hw, rr);
        let is_dest = i == 1;
        if tint || is_dest {
            let fa = if tint { 0.5 } else { 0.42 };
            cv.fill(bb, |q| (dist(q), col_at(q), op * fa));
        }
        if !tint {
            // garis tepi gelap lalu garis warna (asal = garis saja, tujuan = garis + isi)
            let ring = |q: V2| dist(q).abs() - stroke * 0.5;
            cv.fill(bb, |q| (ring(q) - stroke * 0.55, OUTLINE, 0.5 * op));
            cv.fill(bb, |q| (ring(q), col_at(q), op));
        } else {
            let ring = |q: V2| dist(q).abs() - stroke * 0.3;
            cv.fill(bb, |q| (ring(q), col_at(q), op));
        }
    }
}

fn draw_ring(cv: &mut Canvas, p: &Params, h: &Hint, sq: f32) {
    let sc = p.scale;
    let op = rank_base_alpha(p, h.rank);
    let from = square_center(h.x1, h.y1, sq);
    let to = square_center(h.x2, h.y2, sq);
    let p2 = *p;
    let rank = h.rank;
    let (ax0, ay0) = (from.0, from.1);
    let (ax1, ay1) = (to.0, to.1);
    let l2 = ((ax1 - ax0).powi(2) + (ay1 - ay0).powi(2)).max(1.0);
    let bb = bbox(&[from, to], sq * 0.7);
    let rr = sq * 0.38 * sc.max(0.7);
    let w = sq * 0.09 * sc;
    let dist = move |q: V2| {
        let ring = (((q.0 - to.0).powi(2) + (q.1 - to.1).powi(2)).sqrt() - rr).abs() - w * 0.5;
        let dot = ((q.0 - from.0).powi(2) + (q.1 - from.1).powi(2)).sqrt() - sq * 0.11 * sc;
        let line = seg_dist(q, from, to) - w * 0.22;
        // garis tipis dipotong di dalam lingkaran tujuan
        let inside = ((q.0 - to.0).powi(2) + (q.1 - to.1).powi(2)).sqrt() < rr;
        if inside { ring.min(dot) } else { ring.min(dot).min(line.max(0.0) + if line < 0.0 { -0.0001 } else { 0.0 }) }
    };
    cv.fill(bb, |q| (dist(q) - sq * 0.045, OUTLINE, 0.5 * op));
    cv.fill(bb, |q| {
        let t = ((q.0 - ax0) * (ax1 - ax0) + (q.1 - ay0) * (ay1 - ay0)) / l2;
        (dist(q), hint_color(&p2, rank, t), op)
    });
    // isi tipis di tujuan
    cv.fill(bb, |q| {
        let d = ((q.0 - to.0).powi(2) + (q.1 - to.1).powi(2)).sqrt() - rr;
        (d, hint_color(&p2, rank, 1.0), op * 0.22)
    });
}

// ---------- huruf angka (garis) untuk label persen ----------

fn ellipse(cx: f32, cy: f32, rx: f32, ry: f32, n: usize) -> Vec<V2> {
    (0..=n).map(|i| {
        let a = i as f32 / n as f32 * std::f32::consts::TAU;
        (cx + rx * a.cos(), cy + ry * a.sin())
    }).collect()
}

fn glyph(ch: char) -> Vec<Vec<V2>> {
    let six: Vec<V2> = vec![(0.54, 0.08), (0.4, 0.0), (0.2, 0.0), (0.04, 0.2), (0.02, 0.6), (0.06, 0.88), (0.2, 1.0), (0.4, 1.0), (0.56, 0.88), (0.58, 0.66), (0.44, 0.5), (0.2, 0.5), (0.04, 0.64)];
    match ch {
        '0' => vec![ellipse(0.3, 0.5, 0.29, 0.5, 18)],
        '1' => vec![vec![(0.08, 0.22), (0.32, 0.0), (0.32, 1.0)]],
        '2' => vec![vec![(0.02, 0.2), (0.08, 0.07), (0.2, 0.0), (0.4, 0.0), (0.52, 0.07), (0.58, 0.2), (0.55, 0.36), (0.02, 1.0), (0.6, 1.0)]],
        '3' => vec![
            vec![(0.02, 0.06), (0.2, 0.0), (0.42, 0.0), (0.56, 0.1), (0.56, 0.3), (0.4, 0.46), (0.22, 0.48)],
            vec![(0.4, 0.46), (0.58, 0.6), (0.58, 0.82), (0.44, 0.95), (0.2, 1.0), (0.02, 0.94)],
        ],
        '4' => vec![vec![(0.46, 1.0), (0.46, 0.0), (0.0, 0.68), (0.6, 0.68)]],
        '5' => vec![vec![(0.55, 0.0), (0.08, 0.0), (0.04, 0.46), (0.2, 0.42), (0.4, 0.44), (0.56, 0.58), (0.58, 0.78), (0.44, 0.95), (0.2, 1.0), (0.02, 0.92)]],
        '6' => vec![six],
        '7' => vec![vec![(0.0, 0.0), (0.6, 0.0), (0.2, 1.0)]],
        '8' => vec![ellipse(0.3, 0.26, 0.26, 0.25, 16), ellipse(0.3, 0.74, 0.3, 0.27, 16)],
        '9' => vec![six.iter().map(|&(x, y)| (0.6 - x, 1.0 - y)).collect()],
        '%' => vec![ellipse(0.12, 0.15, 0.1, 0.12, 10), ellipse(0.5, 0.85, 0.1, 0.12, 10), vec![(0.58, 0.0), (0.04, 1.0)]],
        'M' => vec![vec![(0.0, 1.0), (0.0, 0.0), (0.3, 0.55), (0.6, 0.0), (0.6, 1.0)]],
        _ => vec![],
    }
}

fn draw_label(cv: &mut Canvas, p: &Params, h: &Hint, sq: f32) {
    if h.pct < 0 {
        return;
    }
    let text = if h.pct >= 1000 { "M".to_string() } else { format!("{}%", h.pct.clamp(0, 100)) };
    let sc = (0.8 + 0.2 * p.scale).clamp(0.8, 1.15);
    let gh = sq * 0.27 * sc; // tinggi huruf
    let adv = |c: char| if c == '%' { gh * 0.98 } else { gh * 0.78 };
    let gw = |c: char| if c == '%' { gh * 0.62 } else { gh * 0.6 };
    let total: f32 = text.chars().map(adv).sum::<f32>() - (adv(text.chars().last().unwrap()) - gw(text.chars().last().unwrap()));
    let pad_x = gh * 0.62;
    let pad_y = gh * 0.52;
    let (pw, ph) = (total + pad_x * 2.0, gh + pad_y * 2.0);
    let to = square_center(h.x2, h.y2, sq);
    let s = sq * 8.0;
    // letakkan di atas tujuan; bila di tepi atas, di bawahnya
    let mut cx = to.0;
    let mut cy = to.1 - sq * 0.5 - ph * 0.15;
    if cy - ph * 0.5 < 1.0 {
        cy = to.1 + sq * 0.5 + ph * 0.15;
    }
    cx = cx.clamp(pw * 0.5 + 1.0, s - pw * 0.5 - 1.0);
    cy = cy.clamp(ph * 0.5 + 1.0, s - ph * 0.5 - 1.0);
    let col = if p.pct_follow {
        hint_color(p, h.rank, 1.0)
    } else {
        rgb(p.pct_color)
    };
    let bbx = (cx - pw * 0.5 - 2.0, cy - ph * 0.5 - 2.0, cx + pw * 0.5 + 2.0, cy + ph * 0.5 + 2.0);
    let op = p.opacity.max(0.55);
    let r = ph * 0.5;
    cv.fill(bbx, |q| (rbox_sd(q, (cx, cy), pw * 0.5, ph * 0.5, r), [8.0, 12.0, 28.0], 0.78 * op));
    // tepi tipis terang
    cv.fill(bbx, |q| ((rbox_sd(q, (cx, cy), pw * 0.5, ph * 0.5, r)).abs() - 0.5, [255.0, 255.0, 255.0], 0.18 * op));
    let mut x = cx - total * 0.5;
    let top = cy - gh * 0.5;
    let stroke = (gh * 0.15).max(1.4);
    for ch in text.chars() {
        let polys: Vec<Vec<V2>> = glyph(ch)
            .into_iter()
            .map(|pl| pl.into_iter().map(|(gx, gy)| (x + gx * gh, top + gy * gh)).collect())
            .collect();
        let gb = (x - stroke, top - stroke, x + gw(ch) + stroke, top + gh + stroke);
        cv.fill(gb, |q| {
            let mut d = f32::MAX;
            for pl in &polys {
                d = d.min(poly_dist(q, pl));
            }
            (d - stroke * 0.5, col, op.max(0.9))
        });
        x += adv(ch);
    }
}

/// Gambar semua hint ke `out` (size*size, ARGB lurus). Hint ditumpuk dari peringkat terendah ke terbaik.
pub fn render(out: &mut [u32], size: usize, p: &Params, hints: &[Hint]) {
    for o in out.iter_mut() {
        *o = 0;
    }
    if size < 8 || out.len() < size * size {
        return;
    }
    let sq = size as f32 / 8.0;
    let mut cv = Canvas::new(size);
    let mut order: Vec<&Hint> = hints.iter().collect();
    order.sort_by(|a, b| b.rank.cmp(&a.rank));
    for h in &order {
        match p.shape {
            SHAPE_BOX | SHAPE_TINT => draw_squares(&mut cv, p, h, sq),
            SHAPE_RING => draw_ring(&mut cv, p, h, sq),
            _ => draw_arrow(&mut cv, p, h, sq),
        }
    }
    if p.show_pct {
        for h in &order {
            draw_label(&mut cv, p, h, sq);
        }
    }
    cv.into_argb(&mut out[..size * size]);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn params(shape: i32) -> Params {
        Params {
            shape,
            scale: 1.0,
            opacity: 1.0,
            color_mode: 0,
            colors: [0xFF00E664, 0xFFFFDC00, 0xFFFF2846],
            show_pct: true,
            pct_follow: true,
            pct_color: 0xFFFFFFFF,
        }
    }

    fn hints() -> Vec<Hint> {
        vec![
            Hint { x1: 6.5, y1: 7.5, x2: 5.5, y2: 5.5, pct: 88, rank: 0 },
            Hint { x1: 4.5, y1: 6.5, x2: 4.5, y2: 4.5, pct: 74, rank: 1 },
            Hint { x1: 3.5, y1: 6.5, x2: 3.5, y2: 4.5, pct: 100, rank: 2 },
        ]
    }

    #[test]
    fn every_shape_draws_something() {
        for s in 0..=6 {
            let mut buf = vec![0u32; 256 * 256];
            render(&mut buf, 256, &params(s), &hints());
            let n = buf.iter().filter(|&&p| p >> 24 > 0).count();
            assert!(n > 500, "shape {s} hanya {n} piksel");
        }
    }

    #[test]
    fn opacity_zero_is_empty_and_scale_changes_area() {
        let mut p = params(0);
        p.show_pct = false;
        p.opacity = 0.0;
        let mut buf = vec![0u32; 128 * 128];
        render(&mut buf, 128, &p, &hints());
        assert!(buf.iter().all(|&x| x >> 24 == 0));
        p.opacity = 1.0;
        render(&mut buf, 128, &p, &hints());
        let small = buf.iter().filter(|&&x| x >> 24 > 0).count();
        p.scale = 1.5;
        render(&mut buf, 128, &p, &hints());
        let big = buf.iter().filter(|&&x| x >> 24 > 0).count();
        assert!(big > small);
    }

    #[test]
    fn no_panic_on_edges() {
        let h = vec![Hint { x1: 0.5, y1: 0.5, x2: 7.5, y2: 0.5, pct: 99, rank: 0 }, Hint { x1: 0.5, y1: 0.5, x2: 0.5, y2: 0.5, pct: -1, rank: 1 }];
        for s in 0..=6 {
            let mut buf = vec![0u32; 64 * 64];
            render(&mut buf, 64, &params(s), &h);
        }
    }

    #[test]
    fn dump_ppm() {
        if std::env::var("HINT_DUMP").is_err() {
            return;
        }
        for s in 0..=6 {
            let size = 480;
            let mut buf = vec![0u32; size * size];
            render(&mut buf, size, &params(s), &hints());
            let mut out = Vec::new();
            for y in 0..size {
                for x in 0..size {
                    let bgc = if ((x / 60) + (y / 60)) % 2 == 0 { [235.0, 236.0, 208.0] } else { [119.0, 149.0, 86.0] };
                    let p = buf[y * size + x];
                    let a = (p >> 24) as f32 / 255.0;
                    let ch = [((p >> 16) & 255) as f32, ((p >> 8) & 255) as f32, (p & 255) as f32];
                    for k in 0..3 {
                        out.push((ch[k] * a + bgc[k] * (1.0 - a)) as u8);
                    }
                }
            }
            let mut f = format!("P6\n{size} {size}\n255\n").into_bytes();
            f.extend(out);
            std::fs::write(format!("/tmp/hint_{s}.ppm"), f).unwrap();
        }
    }
}

//! Port Rust dari Vision.java: deteksi papan + pengenalan bidak (CNN kecil).
//! Aritmetika dibuat sama dengan versi Java supaya hasilnya identik.

use std::cmp::Ordering;
use std::sync::OnceLock;

pub const CLS: &[u8; 13] = b".PNBRQKpnbrqk";
const SIZES: [usize; 10] = [3 * 3 * 2 * 8, 8, 3 * 3 * 8 * 16, 16, 3 * 3 * 16 * 32, 32, 512 * 64, 64, 64 * 13, 13];

pub struct Model {
    p: Vec<Vec<f32>>,
}

static MODEL: OnceLock<Model> = OnceLock::new();

pub fn init(bytes: &[u8]) -> bool {
    if MODEL.get().is_some() {
        return true;
    }
    let mut off = 0usize;
    let mut p = Vec::with_capacity(10);
    for n in SIZES {
        let need = n * 4;
        if off + need > bytes.len() {
            return false;
        }
        let mut f = Vec::with_capacity(n);
        for c in bytes[off..off + need].chunks_exact(4) {
            f.push(f32::from_le_bytes([c[0], c[1], c[2], c[3]]));
        }
        p.push(f);
        off += need;
    }
    let _ = MODEL.set(Model { p });
    true
}

#[inline]
fn jround(x: f32) -> i32 {
    (x + 0.5).floor() as i32
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Board {
    pub x: f32,
    pub y: f32,
    pub s: f32,
}

// ---------- Deteksi papan ----------
fn shrink(g: &[i32], w: usize, h: usize, nw: usize, nh: usize) -> Vec<f32> {
    let mut o = vec![0f32; nw * nh];
    for y in 0..nh {
        let y0 = y * h / nh;
        let y1 = (y0 + 1).max((y + 1) * h / nh);
        for x in 0..nw {
            let x0 = x * w / nw;
            let x1 = (x0 + 1).max((x + 1) * w / nw);
            let mut sum: i32 = 0;
            for j in y0..y1 {
                let row = &g[j * w + x0..j * w + x1];
                for v in row {
                    sum += *v;
                }
            }
            o[y * nw + x] = sum as f32 / ((y1 - y0) * (x1 - x0)) as f32;
        }
    }
    o
}

/// Profil + tabel puncak (maks 3 tetangga) agar peak() murah; semantik sama dengan Java.
struct Prof {
    a: Vec<f32>,
    pk: Vec<f32>, // indeks i = -1..=len+1 (offset 1)
}

impl Prof {
    fn new(a: Vec<f32>) -> Prof {
        let len = a.len() as i32;
        let mut pk = vec![0f32; a.len() + 3];
        for i in -1..=len + 1 {
            let lo = (i - 1).max(0);
            let hi = (i + 1).min(len - 1);
            let mut m = 0f32;
            let mut k = lo;
            while k <= hi {
                let v = a[k as usize];
                if v > m {
                    m = v;
                }
                k += 1;
            }
            pk[(i + 1) as usize] = m;
        }
        Prof { a, pk }
    }

    #[inline]
    fn peak(&self, pos: f32) -> f32 {
        let i = jround(pos);
        let len = self.a.len() as i32;
        if i < -1 || i > len + 1 {
            0.0
        } else {
            self.pk[(i + 1) as usize]
        }
    }

    fn lines(&self, o: f32, s: f32) -> f32 {
        let mut v = 0f32;
        for k in 1..8 {
            v += self.peak(o + k as f32 * s);
        }
        let last = self.a.len() as i32 - 1;
        for k in 0..8 {
            let idx = jround(o + (k as f32 + 0.5) * s).min(last).max(0);
            v -= self.a[idx as usize];
        }
        v
    }
}

fn median(v: &[f32]) -> f32 {
    let n = v.len();
    let mut c = v.to_vec();
    c.sort_by(|a, b| a.partial_cmp(b).unwrap_or(Ordering::Equal));
    (c[(n - 1) / 2] + c[n / 2]) / 2.0
}

/// {proporsi kotak yang konsisten, skor}
fn checker<G: Fn(i32, i32) -> f32>(get: G, w: i32, h: i32, x0: f32, y0: f32, s: f32) -> (f32, f32) {
    let mut v = [[0f32; 32]; 2];
    let mut n = [0usize; 2];
    let mut q = [0f32; 4];
    for r in 0..8 {
        for c in 0..8 {
            for k in 0..4 {
                let x = (x0 + (c as f32 + if k & 1 == 0 { 0.09 } else { 0.91 }) * s) as i32;
                let y = (y0 + (r as f32 + if k & 2 == 0 { 0.09 } else { 0.91 }) * s) as i32;
                q[k] = get(x.clamp(0, w - 1), y.clamp(0, h - 1));
            }
            let par = ((r + c) & 1) as usize;
            v[par][n[par]] = median(&q);
            n[par] += 1;
        }
    }
    let m0 = median(&v[0]);
    let m1 = median(&v[1]);
    let diff = (m0 - m1).abs();
    if diff < 14.0 {
        return (0.0, 0.0);
    }
    let mut ok = 0;
    for i in 0..32 {
        if (v[0][i] - m0).abs() < diff * 0.4 {
            ok += 1;
        }
        if (v[1][i] - m1).abs() < diff * 0.4 {
            ok += 1;
        }
    }
    let frac = ok as f32 / 64.0;
    (frac, frac * frac * frac * diff.min(50.0))
}

fn profile_x<G: Fn(usize) -> f32>(get: G, w: usize, y0: usize, y1: usize) -> Vec<f32> {
    let mut a = vec![0f32; w];
    for y in y0..y1 {
        for x in 1..w {
            a[x] += (get(y * w + x) - get(y * w + x - 1)).abs().min(40.0);
        }
    }
    a
}

fn profile_y<G: Fn(usize) -> f32>(get: G, w: usize, h: usize, x0: usize, x1: usize) -> Vec<f32> {
    let mut a = vec![0f32; h];
    for y in 1..h {
        for x in x0..x1 {
            a[y] += (get(y * w + x) - get((y - 1) * w + x)).abs().min(40.0);
        }
    }
    a
}

fn fit(a: &[f32], o: f32, s: f32, r: f32) -> (f32, f32) {
    let mut best = -1f32;
    let mut bo = o;
    let mut bs = s;
    let mut ds = -r * 0.6;
    while ds <= r * 0.6 {
        let mut d = -r * 2.5;
        while d <= r * 2.5 {
            let mut v = 0f32;
            for k in 1..8 {
                let i = jround(o + d + k as f32 * (s + ds));
                if i >= 0 && (i as usize) < a.len() {
                    v += a[i as usize];
                }
            }
            if v > best {
                best = v;
                bo = o + d;
                bs = s + ds;
            }
            d += 0.5;
        }
        ds += 0.2;
    }
    (bo, bs)
}

fn refine(gray: &[i32], w: usize, h: usize, x: f32, y: f32, s: f32) -> Board {
    let r = w as f32 / 360.0 + 1.0;
    let ya = (y as i32).max(0) as usize;
    let yb = (((y + 8.0 * s) as i32).min(h as i32)).max(0) as usize;
    let xa = (x as i32).max(0) as usize;
    let xb = (((x + 8.0 * s) as i32).min(w as i32)).max(0) as usize;
    let (yb, xb) = (yb.max(ya), xb.max(xa));
    // fit() hanya membaca indeks di sekitar [o + s - 3.1r, o + 7s + 6.7r]; hitung jendela itu saja
    let win = |o: f32, lim: usize| -> (usize, usize) {
        let lo = ((o + s - 3.1 * r - 3.0).floor() as i32).max(1) as usize;
        let hi = (((o + 7.0 * s + 6.7 * r + 3.0).ceil() as i32).max(0) as usize).min(lim);
        (lo.min(hi), hi)
    };
    let (cx0, cx1) = win(x, w);
    let (ry0, ry1) = win(y, h);
    let mut px = vec![0f32; w];
    for yy in ya..yb {
        let row = &gray[yy * w..yy * w + w];
        for xx in cx0..cx1 {
            px[xx] += ((row[xx] - row[xx - 1]).abs() as f32).min(40.0);
        }
    }
    let mut py = vec![0f32; h];
    for yy in ry0..ry1 {
        let cur = &gray[yy * w..yy * w + w];
        let prv = &gray[(yy - 1) * w..(yy - 1) * w + w];
        let mut acc = 0f32;
        for xx in xa..xb {
            acc += ((cur[xx] - prv[xx]).abs() as f32).min(40.0);
        }
        py[yy] = acc;
    }
    let a = fit(&px, x, s, r);
    let b = fit(&py, y, s, r);
    let ns = (a.1 + b.1) / 2.0;
    Board { x: a.0 + 4.0 * (a.1 - ns), y: b.0 + 4.0 * (b.1 - ns), s: ns }
}

/// Cari papan 8x8 di layar; None bila tidak ada.
pub fn detect(gray: &[i32], w: usize, h: usize) -> Option<Board> {
    if w == 0 || h == 0 || gray.len() < w * h {
        return None;
    }
    let nw = 360usize;
    let nh = jround(h as f32 * 360.0 / w as f32).max(1) as usize;
    let g = shrink(gray, w, h, nw, nh);
    let px = Prof::new(profile_x(|i| g[i], nw, 0, nh));
    let mut cand: Vec<[f32; 3]> = Vec::new();
    let nwf = nw as f32;
    let mut s = nwf * 0.07;
    while s <= nwf / 8.0 + 0.01 {
        let mut best = -1e9f32;
        let mut bx = 0f32;
        let mut second = -1e9f32;
        let mut sx = 0f32;
        let mut x = 0i32;
        while x as f32 + 8.0 * s <= (nw + 1) as f32 {
            let v = px.lines(x as f32, s);
            if v > best {
                if x as f32 - bx > s / 2.0 {
                    second = best;
                    sx = bx;
                }
                best = v;
                bx = x as f32;
            } else if v > second && x as f32 - bx > s / 2.0 {
                second = v;
                sx = x as f32;
            }
            x += 1;
        }
        if best > -1e9 {
            cand.push([best, bx, s]);
        }
        if second > -1e9 {
            cand.push([second, sx, s]);
        }
        s += 0.25;
    }
    let mut m = 0f32;
    while m <= 16.0 {
        cand.push([f32::MAX, m, (nw as f32 - 2.0 * m) / 8.0]);
        m += 2.0;
    }
    cand.sort_by(|a, b| b[0].partial_cmp(&a[0]).unwrap_or(Ordering::Equal));
    let ncand = cand.len().min(60);
    // tiap kandidat independen: hitung paralel, lalu gabungkan berurutan (hasil sama dengan versi Java)
    let eval = |i: usize| -> Vec<(f32, f32, f32, f32, f32)> {
        let x = cand[i][1];
        let s = cand[i][2];
        let xe = ((x + 8.0 * s) as i32).min(nw as i32).max(0) as usize;
        let py = Prof::new(profile_y(|i| g[i], nw, nh, (x as i32).max(0) as usize, xe));
        let mut top = [-1e9f32; 4];
        let mut ty = [0i32; 4];
        let mut y = 0i32;
        while y as f32 + 8.0 * s <= nh as f32 {
            let v = py.lines(y as f32, s) + 0.5 * (py.peak(y as f32) + py.peak(y as f32 + 8.0 * s));
            for k in 0..4 {
                if v > top[k] {
                    let mut j = 3;
                    while j > k {
                        top[j] = top[j - 1];
                        ty[j] = ty[j - 1];
                        j -= 1;
                    }
                    top[k] = v;
                    ty[k] = y;
                    break;
                }
            }
            y += 1;
        }
        let mut out = Vec::new();
        for k in 0..4 {
            if top[k] <= -1e9 {
                continue;
            }
            let c = checker(|xx, yy| g[yy as usize * nw + xx as usize], nw as i32, nh as i32, x, ty[k] as f32, s);
            out.push((c.1 * (1.0 + s / nw as f32), c.0, x, ty[k] as f32, s));
        }
        out
    };
    let idx: Vec<usize> = (0..ncand).collect();
    let nt = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(1).min(4).max(1);
    let results: Vec<Vec<(f32, f32, f32, f32, f32)>> = if nt > 1 {
        let chunk = (ncand + nt - 1) / nt;
        std::thread::scope(|sc| {
            let hs: Vec<_> = idx.chunks(chunk.max(1)).map(|part| sc.spawn(|| part.iter().map(|&i| eval(i)).collect::<Vec<_>>())).collect();
            hs.into_iter().flat_map(|h| h.join().unwrap()).collect()
        })
    } else {
        idx.iter().map(|&i| eval(i)).collect()
    };
    let mut best_score = 0f32;
    let mut best_frac = 0f32;
    let (mut bx, mut by, mut bs) = (0f32, 0f32, 0f32);
    for r in results {
        for (score, frac, x, y, s) in r {
            if score > best_score {
                best_score = score;
                best_frac = frac;
                bx = x;
                by = y;
                bs = s;
            }
        }
    }
    if best_frac < 0.72 {
        return None;
    }
    Some(refine(gray, w, h, bx * w as f32 / nw as f32, by * w as f32 / nw as f32, bs * w as f32 / nw as f32))
}

/// Apakah papan yang tersimpan masih ada di tempatnya.
pub fn present(gray: &[i32], w: usize, h: usize, b: Board) -> bool {
    if w == 0 || h == 0 || gray.len() < w * h {
        return false;
    }
    checker(|x, y| gray[y as usize * w + x as usize] as f32, w as i32, h as i32, b.x, b.y, b.s).0 >= 0.72
}

// ---------- Pengenalan bidak ----------
fn cell(g: &[i32], w: usize, h: usize, x0: f32, y0: f32, s: f32) -> [f32; 1024] {
    let mut o = [0f32; 1024];
    let st = s / 32.0;
    let (wi, hi) = (w as i32, h as i32);
    for y in 0..32 {
        for x in 0..32 {
            let ax = x0 + x as f32 * st;
            let bx = ax + st;
            let ay = y0 + y as f32 * st;
            let by = ay + st;
            let mut sum = 0f32;
            let mut area = 0f32;
            let mut j = ay.floor() as i32;
            while (j as f32) < by {
                let mut i = ax.floor() as i32;
                while (i as f32) < bx {
                    let wt = ((i as f32 + 1.0).min(bx) - (i as f32).max(ax)) * ((j as f32 + 1.0).min(by) - (j as f32).max(ay));
                    if wt > 0.0 {
                        let jj = j.clamp(0, hi - 1) as usize;
                        let ii = i.clamp(0, wi - 1) as usize;
                        sum += wt * g[jj * w + ii] as f32;
                        area += wt;
                    }
                    i += 1;
                }
                j += 1;
            }
            o[y * 32 + x] = sum / area / 255.0;
        }
    }
    o
}

fn conv<const CO: usize>(inp: &[f32], n: usize, ci: usize, k: &[f32], b: &[f32]) -> Vec<f32> {
    let mut o = vec![0f32; n * n * CO];
    for y in 0..n {
        for x in 0..n {
            let oi = (y * n + x) * CO;
            let mut acc = [0f32; CO];
            acc.copy_from_slice(&b[..CO]);
            for dy in 0..3usize {
                let yy = y as i32 + dy as i32 - 1;
                if yy < 0 || yy >= n as i32 {
                    continue;
                }
                for dx in 0..3usize {
                    let xx = x as i32 + dx as i32 - 1;
                    if xx < 0 || xx >= n as i32 {
                        continue;
                    }
                    let base = (yy as usize * n + xx as usize) * ci;
                    for i in 0..ci {
                        let v = inp[base + i];
                        let ki = ((dy * 3 + dx) * ci + i) * CO;
                        let ks: &[f32; CO] = k[ki..ki + CO].try_into().unwrap();
                        for c in 0..CO {
                            acc[c] += v * ks[c];
                        }
                    }
                }
            }
            for c in 0..CO {
                o[oi + c] = if acc[c] < 0.0 { 0.0 } else { acc[c] };
            }
        }
    }
    o
}

fn pool(inp: &[f32], n: usize, ch: usize) -> Vec<f32> {
    let m = n / 2;
    let mut o = vec![0f32; m * m * ch];
    for y in 0..m {
        for x in 0..m {
            for c in 0..ch {
                let i = (2 * y * n + 2 * x) * ch + c;
                let a = inp[i].max(inp[i + ch]);
                let b = inp[i + n * ch].max(inp[i + n * ch + ch]);
                o[(y * m + x) * ch + c] = a.max(b);
            }
        }
    }
    o
}

fn dense(inp: &[f32], w: &[f32], b: &[f32]) -> Vec<f32> {
    let mut o = b.to_vec();
    let n = o.len();
    for i in 0..inp.len() {
        let v = inp[i];
        if v != 0.0 {
            let ws = &w[i * n..i * n + n];
            for j in 0..n {
                o[j] += v * ws[j];
            }
        }
    }
    o
}

/// Petak kosong: bagian tengah rata (tanpa gambar bidak).
fn flat(c: &[f32; 1024]) -> bool {
    let mut mn = 9f32;
    let mut mx = -9f32;
    for y in 8..24 {
        for x in 8..24 {
            let v = c[y * 32 + x];
            if v < mn {
                mn = v;
            }
            if v > mx {
                mx = v;
            }
        }
    }
    mx - mn < 0.05
}

fn probs(m: &Model, c: &[f32; 1024]) -> [f32; 13] {
    let mut ring = [0f32; 256];
    let mut n = 0;
    for y in [0usize, 1, 30, 31] {
        for x in 0..32 {
            ring[n] = c[y * 32 + x];
            n += 1;
        }
    }
    for y in 0..32 {
        for x in [0usize, 1, 30, 31] {
            ring[n] = c[y * 32 + x];
            n += 1;
        }
    }
    let bg = median(&ring);
    let mut inp = vec![0f32; 2048];
    for i in 0..1024 {
        inp[2 * i] = c[i] - 0.5;
        inp[2 * i + 1] = c[i] - bg;
    }
    let p = &m.p;
    let mut a = pool(&conv::<8>(&inp, 32, 2, &p[0], &p[1]), 32, 8);
    a = pool(&conv::<16>(&a, 16, 8, &p[2], &p[3]), 16, 16);
    a = pool(&conv::<32>(&a, 8, 16, &p[4], &p[5]), 8, 32);
    let mut a = dense(&a, &p[6], &p[7]);
    for v in a.iter_mut() {
        if *v < 0.0 {
            *v = 0.0;
        }
    }
    let a = dense(&a, &p[8], &p[9]);
    let mut mx = a[0];
    for i in 1..13 {
        if a[i] > mx {
            mx = a[i];
        }
    }
    let mut out = [0f32; 13];
    let mut sum = 0f32;
    for i in 0..13 {
        out[i] = ((a[i] - mx) as f64).exp() as f32;
        sum += out[i];
    }
    for i in 0..13 {
        out[i] /= sum;
    }
    out
}

fn classify_at(m: &Model, g: &[i32], w: usize, h: usize, x0: f32, y0: f32, s: f32) -> u8 {
    let c = cell(g, w, h, x0, y0, s);
    if flat(&c) {
        return b'.';
    }
    let pr = probs(m, &c);
    let j = s / 64.0;
    let p1 = probs(m, &cell(g, w, h, x0 + j, y0 + j, s));
    let p2 = probs(m, &cell(g, w, h, x0 - j, y0 - j, s));
    let mut best = 0usize;
    let mut bv = -1f32;
    for i in 0..13 {
        let v = 2.0 * pr[i] + p1[i] + p2[i];
        if v > bv {
            bv = v;
            best = i;
        }
    }
    CLS[best]
}

/// Baca papan. mask None = semua petak; selain itu hanya petak ber-mask yang dibaca ulang,
/// sisanya disalin dari prev (64 karakter, baris-demi-baris). Hasil [r*8+c] dalam ASCII.
pub fn read(gray: &[i32], w: usize, h: usize, b: Board, mask: Option<&[bool; 64]>, prev: Option<&[u16; 64]>) -> Option<[u16; 64]> {
    let m = MODEL.get()?;
    if w == 0 || h == 0 || gray.len() < w * h {
        return None;
    }
    let mut res = [b'.' as u16; 64];
    if let Some(p) = prev {
        res = *p;
    }
    let todo: Vec<usize> = (0..64).filter(|&i| mask.map_or(true, |mk| mk[i])).collect();
    let one = |i: usize| -> u16 {
        let (r, c) = (i / 8, i % 8);
        classify_at(m, gray, w, h, b.x + c as f32 * b.s, b.y + r as f32 * b.s, b.s) as u16
    };
    if todo.len() >= 6 {
        let nt = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(1).min(4).max(1);
        let chunk = (todo.len() + nt - 1) / nt;
        let outs: Vec<Vec<(usize, u16)>> = std::thread::scope(|sc| {
            let hs: Vec<_> = todo
                .chunks(chunk)
                .map(|part| sc.spawn(|| part.iter().map(|&i| (i, one(i))).collect::<Vec<_>>()))
                .collect();
            hs.into_iter().map(|h| h.join().unwrap()).collect()
        });
        for o in outs {
            for (i, ch) in o {
                res[i] = ch;
            }
        }
    } else {
        for &i in &todo {
            res[i] = one(i);
        }
    }
    Some(res)
}

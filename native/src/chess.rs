//! Aturan catur ringan (tanpa hak rokade & en passant) untuk membenarkan salah baca bidak.
//! Papan = 64 byte ASCII, baris demi baris, indeks 0 = a8 (rank 8). Huruf besar = putih, '.' = kosong.

pub type Grid = [u8; 64];

const KN: [(i32, i32); 8] = [(1, 2), (2, 1), (-1, 2), (-2, 1), (1, -2), (2, -1), (-1, -2), (-2, -1)];
const DIAG: [(i32, i32); 4] = [(1, 1), (1, -1), (-1, 1), (-1, -1)];
const ORTH: [(i32, i32); 4] = [(1, 0), (-1, 0), (0, 1), (0, -1)];

#[inline]
fn inb(r: i32, c: i32) -> bool {
    (0..8).contains(&r) && (0..8).contains(&c)
}
#[inline]
fn at(g: &Grid, r: i32, c: i32, p: u8) -> bool {
    inb(r, c) && g[(r * 8 + c) as usize] == p
}
#[inline]
fn is_white(p: u8) -> bool {
    p.is_ascii_uppercase()
}

pub fn parse(s: &str) -> Option<Grid> {
    let b = s.as_bytes();
    if b.len() != 64 {
        return None;
    }
    let mut g = [b'.'; 64];
    g.copy_from_slice(b);
    Some(g)
}

pub fn to_string(g: &Grid) -> String {
    g.iter().map(|&b| b as char).collect()
}

/// Tebak warna di bawah dari letak rata-rata bidak & raja.
pub fn white_at_bottom(g: &Grid) -> bool {
    let (mut w, mut b, mut nw, mut nb) = (0f32, 0f32, 0i32, 0i32);
    for r in 0..8 {
        for c in 0..8 {
            let ch = g[r * 8 + c];
            if ch == b'.' {
                continue;
            }
            let u = ch.to_ascii_uppercase();
            let k = if u == b'P' { 3 } else if u == b'K' { 2 } else { 1 };
            if is_white(ch) {
                w += (r as i32 * k) as f32;
                nw += k;
            } else {
                b += (r as i32 * k) as f32;
                nb += k;
            }
        }
    }
    nw == 0 || nb == 0 || w / nw as f32 >= b / nb as f32
}

pub fn rotate(g: &Grid) -> Grid {
    let mut o = [b'.'; 64];
    for i in 0..64 {
        o[63 - i] = g[i];
    }
    o
}

/// Apakah raja warna itu sedang diserang.
pub fn in_check(g: &Grid, white: bool) -> bool {
    let king = if white { b'K' } else { b'k' };
    let (pw, n, k, b, r_, q) = if white {
        (b'p', b'n', b'k', b'b', b'r', b'q')
    } else {
        (b'P', b'N', b'K', b'B', b'R', b'Q')
    };
    for r in 0..8i32 {
        for c in 0..8i32 {
            if g[(r * 8 + c) as usize] != king {
                continue;
            }
            let pr = if white { r - 1 } else { r + 1 };
            if at(g, pr, c - 1, pw) || at(g, pr, c + 1, pw) {
                return true;
            }
            for (dr, dc) in KN {
                if at(g, r + dr, c + dc, n) {
                    return true;
                }
            }
            for dr in -1..=1 {
                for dc in -1..=1 {
                    if dr == 0 && dc == 0 {
                        continue;
                    }
                    if at(g, r + dr, c + dc, k) {
                        return true;
                    }
                    let (mut y, mut x) = (r + dr, c + dc);
                    while inb(y, x) {
                        let p = g[(y * 8 + x) as usize];
                        if p != b'.' {
                            if p == q || p == if dr != 0 && dc != 0 { b } else { r_ } {
                                return true;
                            }
                            break;
                        }
                        y += dr;
                        x += dc;
                    }
                }
            }
        }
    }
    false
}

/// None jika posisi sah, selain itu alasannya.
pub fn problem(g: &Grid) -> Option<String> {
    let (mut kw, mut kb, mut pw, mut pb, mut w, mut b) = (0, 0, 0, 0, 0, 0);
    for r in 0..8 {
        for c in 0..8 {
            let ch = g[r * 8 + c];
            match ch {
                b'K' => kw += 1,
                b'k' => kb += 1,
                b'P' => pw += 1,
                b'p' => pb += 1,
                _ => {}
            }
            if ch != b'.' {
                if is_white(ch) {
                    w += 1
                } else {
                    b += 1
                }
            }
            if (r == 0 || r == 7) && (ch == b'p' || ch == b'P') {
                return Some("pion di baris ujung".into());
            }
        }
    }
    if kw != 1 {
        return Some(format!("raja putih terbaca {kw}"));
    }
    if kb != 1 {
        return Some(format!("raja hitam terbaca {kb}"));
    }
    if pw > 8 || pb > 8 || w > 16 || b > 16 {
        return Some("bidak terlalu banyak".into());
    }
    if in_check(g, true) && in_check(g, false) {
        return Some("kedua raja skak".into());
    }
    None
}

pub fn fen(g: &Grid) -> String {
    let mut s = String::with_capacity(72);
    for r in 0..8 {
        let mut e = 0;
        for c in 0..8 {
            let ch = g[r * 8 + c];
            if ch == b'.' {
                e += 1;
                continue;
            }
            if e > 0 {
                s.push(char::from(b'0' + e));
                e = 0;
            }
            s.push(ch as char);
        }
        if e > 0 {
            s.push(char::from(b'0' + e));
        }
        if r < 7 {
            s.push('/');
        }
    }
    s
}

pub fn castling(g: &Grid) -> String {
    let mut s = String::new();
    if g[7 * 8 + 4] == b'K' {
        if g[7 * 8 + 7] == b'R' {
            s.push('K');
        }
        if g[7 * 8] == b'R' {
            s.push('Q');
        }
    }
    if g[4] == b'k' {
        if g[7] == b'r' {
            s.push('k');
        }
        if g[0] == b'r' {
            s.push('q');
        }
    }
    if s.is_empty() {
        "-".into()
    } else {
        s
    }
}

fn add_move(out: &mut Vec<Grid>, g: &Grid, r: i32, c: i32, r2: i32, c2: i32, np: u8, white: bool) {
    let mut n = *g;
    n[(r2 * 8 + c2) as usize] = np;
    n[(r * 8 + c) as usize] = b'.';
    if !in_check(&n, white) {
        out.push(n);
    }
}

fn pawn_to(out: &mut Vec<Grid>, g: &Grid, r: i32, c: i32, r2: i32, c2: i32, p: u8, white: bool, promo: bool) {
    if !promo {
        add_move(out, g, r, c, r2, c2, p, white);
        return;
    }
    for q in *b"QRBN" {
        add_move(out, g, r, c, r2, c2, if white { q } else { q.to_ascii_lowercase() }, white);
    }
}

fn step(out: &mut Vec<Grid>, g: &Grid, r: i32, c: i32, r2: i32, c2: i32, p: u8, white: bool) {
    if !inb(r2, c2) {
        return;
    }
    let t = g[(r2 * 8 + c2) as usize];
    if t != b'.' && is_white(t) == white {
        return;
    }
    add_move(out, g, r, c, r2, c2, p, white);
}

fn slide(out: &mut Vec<Grid>, g: &Grid, r: i32, c: i32, dirs: &[(i32, i32)], p: u8, white: bool) {
    for &(dr, dc) in dirs {
        let (mut y, mut x) = (r + dr, c + dc);
        while inb(y, x) {
            let t = g[(y * 8 + x) as usize];
            if t == b'.' {
                add_move(out, g, r, c, y, x, p, white);
            } else {
                if is_white(t) != white {
                    add_move(out, g, r, c, y, x, p, white);
                }
                break;
            }
            y += dr;
            x += dc;
        }
    }
}

fn safe(g: &Grid, r: i32, c: i32, white: bool) -> bool {
    let mut n = *g;
    n[(r * 8 + c) as usize] = n[(r * 8 + 4) as usize];
    n[(r * 8 + 4) as usize] = b'.';
    !in_check(&n, white)
}

fn castle(out: &mut Vec<Grid>, g: &Grid, r: i32, c: i32, white: bool) {
    let home = if white { 7 } else { 0 };
    if r != home || c != 4 || in_check(g, white) {
        return;
    }
    let rook = if white { b'R' } else { b'r' };
    let i = |col: i32| (r * 8 + col) as usize;
    if g[i(7)] == rook && g[i(5)] == b'.' && g[i(6)] == b'.' && safe(g, r, 5, white) {
        let mut n = *g;
        n[i(4)] = b'.';
        n[i(7)] = b'.';
        n[i(6)] = g[i(4)];
        n[i(5)] = rook;
        if !in_check(&n, white) {
            out.push(n);
        }
    }
    if g[i(0)] == rook && g[i(1)] == b'.' && g[i(2)] == b'.' && g[i(3)] == b'.' && safe(g, r, 3, white) {
        let mut n = *g;
        n[i(4)] = b'.';
        n[i(0)] = b'.';
        n[i(2)] = g[i(4)];
        n[i(3)] = rook;
        if !in_check(&n, white) {
            out.push(n);
        }
    }
}

/// Semua posisi hasil satu langkah sah oleh warna itu.
pub fn successors(g: &Grid, white: bool) -> Vec<Grid> {
    let mut out = Vec::with_capacity(48);
    for r in 0..8i32 {
        for c in 0..8i32 {
            let p = g[(r * 8 + c) as usize];
            if p == b'.' || is_white(p) != white {
                continue;
            }
            match p.to_ascii_uppercase() {
                b'P' => {
                    let d = if white { -1 } else { 1 };
                    let start = if white { 6 } else { 1 };
                    let last = if white { 0 } else { 7 };
                    let r2 = r + d;
                    if inb(r2, c) && g[(r2 * 8 + c) as usize] == b'.' {
                        pawn_to(&mut out, g, r, c, r2, c, p, white, r2 == last);
                        if r == start && g[((r + 2 * d) * 8 + c) as usize] == b'.' {
                            add_move(&mut out, g, r, c, r + 2 * d, c, p, white);
                        }
                    }
                    for dc in [-1, 1] {
                        let c2 = c + dc;
                        if inb(r2, c2) {
                            let t = g[(r2 * 8 + c2) as usize];
                            if t != b'.' && is_white(t) != white {
                                pawn_to(&mut out, g, r, c, r2, c2, p, white, r2 == last);
                            }
                        }
                    }
                }
                b'N' => {
                    for (dr, dc) in KN {
                        step(&mut out, g, r, c, r + dr, c + dc, p, white);
                    }
                }
                b'K' => {
                    for dr in -1..=1 {
                        for dc in -1..=1 {
                            if dr != 0 || dc != 0 {
                                step(&mut out, g, r, c, r + dr, c + dc, p, white);
                            }
                        }
                    }
                    castle(&mut out, g, r, c, white);
                }
                b'B' => slide(&mut out, g, r, c, &DIAG, p, white),
                b'R' => slide(&mut out, g, r, c, &ORTH, p, white),
                b'Q' => {
                    slide(&mut out, g, r, c, &DIAG, p, white);
                    slide(&mut out, g, r, c, &ORTH, p, white);
                }
                _ => {}
            }
        }
    }
    out
}

fn dist(a: &Grid, b: &Grid) -> usize {
    a.iter().zip(b.iter()).filter(|(x, y)| x != y).count()
}

/// Jika hasil baca hanya beda 1 petak dari posisi sebelumnya (atau dari satu-satunya
/// langkah sah yang cocok), anggap salah baca dan perbaiki.
pub fn snap(prev: Option<&Grid>, read: &Grid) -> Grid {
    let Some(prev) = prev else { return *read };
    let d0 = dist(prev, read);
    if d0 == 0 {
        return *read;
    }
    if d0 == 1 {
        return *prev;
    }
    let mut best: Option<Grid> = None;
    let mut cands = 0;
    for white in [true, false] {
        for s in successors(prev, white) {
            let d = dist(&s, read);
            if d == 0 {
                return *read;
            }
            if d == 1 {
                best = Some(s);
                cands += 1;
            }
        }
    }
    if cands == 1 {
        best.unwrap()
    } else {
        *read
    }
}

/// Terapkan langkah UCI (e2e4, e1g1, e7e8q) pada salinan papan; urus rokade, en passant, promosi.
pub fn apply_uci(g: &Grid, uci: &str) -> Option<Grid> {
    let u = uci.as_bytes();
    if u.len() < 4 {
        return None;
    }
    let f1 = u[0] as i32 - b'a' as i32;
    let r1 = 8 - (u[1] as i32 - b'0' as i32);
    let f2 = u[2] as i32 - b'a' as i32;
    let r2 = 8 - (u[3] as i32 - b'0' as i32);
    if !inb(r1, f1) || !inb(r2, f2) {
        return None;
    }
    let ix = |r: i32, c: i32| (r * 8 + c) as usize;
    let mut n = *g;
    let mut p = n[ix(r1, f1)];
    if p == b'.' {
        return None;
    }
    let up = p.to_ascii_uppercase();
    if up == b'P' && f1 != f2 && n[ix(r2, f2)] == b'.' {
        n[ix(r1, f2)] = b'.'; // en passant
    }
    if up == b'K' && (f2 - f1).abs() == 2 {
        let (rf, rt) = if f2 > f1 { (7, 5) } else { (0, 3) };
        n[ix(r1, rt)] = n[ix(r1, rf)];
        n[ix(r1, rf)] = b'.';
    }
    n[ix(r1, f1)] = b'.';
    if u.len() >= 5 && up == b'P' {
        let q = u[4];
        p = if is_white(p) { q.to_ascii_uppercase() } else { q.to_ascii_lowercase() };
    }
    n[ix(r2, f2)] = p;
    Some(n)
}

#[cfg(test)]
mod tests {
    use super::*;

    const START: &str = "rnbqkbnrpppppppp................................PPPPPPPPRNBQKBNR";

    fn g(s: &str) -> Grid {
        parse(s).unwrap()
    }

    #[test]
    fn start_basics() {
        let s = g(START);
        assert_eq!(fen(&s), "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR");
        assert_eq!(castling(&s), "KQkq");
        assert!(problem(&s).is_none());
        assert!(white_at_bottom(&s));
        assert!(!white_at_bottom(&rotate(&s)));
        assert_eq!(successors(&s, true).len(), 20);
        assert_eq!(successors(&s, false).len(), 20);
    }

    #[test]
    fn apply_moves() {
        let s = g(START);
        let n = apply_uci(&s, "e2e4").unwrap();
        assert_eq!(fen(&n), "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR");
        assert!(apply_uci(&s, "e4e5").is_none());
        // rokade pendek putih
        let c = g("....k...........................................PPPP....RNBQK..R");
        let n = apply_uci(&c, "e1g1").unwrap();
        assert_eq!(&n[56..64], b"RNBQ.RK.");
    }

    #[test]
    fn snap_fixes_one_square() {
        let prev = g(START);
        let mut read = apply_uci(&prev, "e2e4").unwrap();
        read[8 * 3 + 3] = b'N'; // salah baca satu petak kosong -> N
        let fixed = snap(Some(&prev), &read);
        assert_eq!(fen(&fixed), "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR");
        // posisi sama persis tetap
        assert_eq!(snap(Some(&prev), &prev), prev);
        // tanpa prev -> apa adanya
        assert_eq!(snap(None, &read), read);
    }

    #[test]
    fn check_detection() {
        let mut b = [b'.'; 64];
        b[4] = b'k';
        b[60] = b'K';
        b[4 + 8 * 3] = b'R'; // rook putih di e5 menyerang raja hitam e8
        assert!(in_check(&b, false));
        assert!(!in_check(&b, true));
        assert_eq!(problem(&g(START)), None);
        b[63] = b'P';
        assert_eq!(problem(&b).as_deref(), Some("pion di baris ujung"));
    }
}

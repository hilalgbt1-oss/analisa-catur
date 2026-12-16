//! Uji paritas dengan Vision.java (hanya jalan bila berkas uji ada di /tmp/parity).
use caturfast::vision::{self, Board};
use std::fs;
use std::time::Instant;

fn load(name: &str) -> Option<(Vec<i32>, usize, usize)> {
    let raw = fs::read(format!("/tmp/parity/{name}.gray")).ok()?;
    let w = i32::from_le_bytes(raw[0..4].try_into().unwrap()) as usize;
    let h = i32::from_le_bytes(raw[4..8].try_into().unwrap()) as usize;
    let g = raw[8..].chunks_exact(4).map(|c| i32::from_le_bytes([c[0], c[1], c[2], c[3]])).collect();
    Some((g, w, h))
}

#[test]
fn parity_with_java() {
    let Ok(model) = fs::read("../app/src/main/assets/model.bin") else { return };
    assert!(vision::init(&model));
    for name in ["a", "b", "c", "d"] {
        let Some((g, w, h)) = load(name) else { continue };
        let Ok(exp) = fs::read_to_string(format!("/tmp/parity/{name}.java.txt")) else { continue };
        let mut lines = exp.lines();
        let first = lines.next().unwrap();
        let mut best = u128::MAX;
        let mut b = None;
        for _ in 0..4 {
            let t = Instant::now();
            b = vision::detect(&g, w, h);
            best = best.min(t.elapsed().as_micros());
        }
        if first == "NULL" {
            assert!(b.is_none(), "{name}: java null, rust {:?}", b);
            println!("{name}: detect null (sama) {:.2}ms", best as f64 / 1000.0);
            continue;
        }
        let jb: Vec<f32> = first.split(' ').map(|x| x.parse().unwrap()).collect();
        let b: Board = b.expect("rust detect null");
        assert!((b.x - jb[0]).abs() < 1e-3 && (b.y - jb[1]).abs() < 1e-3 && (b.s - jb[2]).abs() < 1e-3, "{name}: board {:?} vs {:?}", b, jb);
        let pres: bool = lines.next().unwrap().parse().unwrap();
        assert_eq!(vision::present(&g, w, h, b), pres);
        let jr: Vec<String> = (0..8).map(|_| lines.next().unwrap().to_string()).collect();
        let jm: Vec<String> = (0..8).map(|_| lines.next().unwrap().to_string()).collect();
        let mut bestr = u128::MAX;
        let mut r = None;
        for _ in 0..3 {
            let t = Instant::now();
            r = vision::read(&g, w, h, b, None, None);
            bestr = bestr.min(t.elapsed().as_micros());
        }
        let r = r.unwrap();
        let rs: Vec<String> = (0..8).map(|y| (0..8).map(|x| r[y * 8 + x] as u8 as char).collect()).collect();
        assert_eq!(rs, jr, "{name}: read");
        let mut mask = [false; 64];
        for i in 0..64 {
            mask[i] = i * 7 % 5 == 0;
        }
        let prev = [b'x' as u16; 64];
        let mut bestm = u128::MAX;
        let mut m = None;
        for _ in 0..3 {
            let t = Instant::now();
            m = vision::read(&g, w, h, b, Some(&mask), Some(&prev));
            bestm = bestm.min(t.elapsed().as_micros());
        }
        let m = m.unwrap();
        let ms: Vec<String> = (0..8).map(|y| (0..8).map(|x| m[y * 8 + x] as u8 as char).collect()).collect();
        assert_eq!(ms, jm, "{name}: readMasked");
        println!("{name}: SAMA. detect={:.2}ms read={:.2}ms readMasked={:.2}ms board={:?}", best as f64 / 1000.0, bestr as f64 / 1000.0, bestm as f64 / 1000.0, b);
        println!("{}", rs.join("\n"));
    }
}

#[test]
fn gd_ratio_basic() {
    use caturfast::pixels::gd_ratio;
    // 20x20 RGBA: latar terang (200), kotak gelap (10) di x 8..12, y 10..18
    let (w, h, ps) = (20usize, 20usize, 4usize);
    let rs = w * ps;
    let mut buf = vec![255u8; rs * h];
    for y in 0..h {
        for x in 0..w {
            let v = if (8..12).contains(&x) && (10..18).contains(&y) { 10 } else { 200 };
            let i = y * rs + x * ps;
            buf[i] = v; buf[i + 1] = v; buf[i + 2] = v;
        }
    }
    // zona penuh di atas kotak gelap
    let r = gd_ratio(&buf, rs, ps, w, h, 8, 12, 10, 18, 0, 8);
    assert_eq!(r, 10000);
    // zona tanpa rintangan
    let r = gd_ratio(&buf, rs, ps, w, h, 0, 4, 10, 18, 0, 8);
    assert_eq!(r, 0);
    // di luar batas
    assert_eq!(gd_ratio(&buf, rs, ps, w, h, 0, 40, 10, 18, 0, 8), -1);
}

#[test]
fn gray_region_matches_formula() {
    use caturfast::pixels::gray_region;
    let (w, h, ps) = (6usize, 4usize, 4usize);
    let rs = 32usize; // ada padding baris
    let mut buf = vec![0u8; rs * h];
    for y in 0..h { for x in 0..w { let i = y * rs + x * ps; buf[i] = (x * 40) as u8; buf[i+1] = (y * 60) as u8; buf[i+2] = 100; buf[i+3] = 255; } }
    let mut out = vec![0i32; 3 * 2];
    assert!(gray_region(&buf, rs, ps, w, h, 1, 1, 3, 2, &mut out));
    for yy in 0..2 { for xx in 0..3 {
        let (x, y) = (xx + 1, yy + 1);
        let e = ((x * 40) as i32 * 30 + (y * 60) as i32 * 59 + 100 * 11) / 100;
        assert_eq!(out[yy * 3 + xx], e);
    } }
    assert!(!gray_region(&buf, rs, ps, w, h, 4, 1, 3, 2, &mut out));
}

package com.catur.overlay;

import java.io.*;
import java.nio.*;
import java.util.*;

/** Deteksi papan otomatis + pengenalan bidak (CNN kecil). Java murni agar bisa diuji di PC. */
public final class Vision {
    public static final String CLS = ".PNBRQKpnbrqk";
    private final float[][] p = new float[10][];

    public Vision(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] tmp = new byte[65536];
        int rd;
        while ((rd = in.read(tmp)) > 0) bo.write(tmp, 0, rd);
        in.close();
        byte[] all = bo.toByteArray();
        int[] n = {3*3*2*8, 8, 3*3*8*16, 16, 3*3*16*32, 32, 512*64, 64, 64*13, 13};
        ByteBuffer bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        int off = 0;
        for (int i = 0; i < n.length; i++) {
            if (off + n[i] * 4 > all.length) throw new EOFException();
            p[i] = new float[n[i]];
            bb.position(off);
            bb.asFloatBuffer().get(p[i]);
            off += n[i] * 4;
        }
        // inti Rust: bobot sama persis; kalau gagal tetap jalan dengan Java
        if (Native.ok && !Native.ready) {
            try { Native.ready = Native.nInit(all); } catch (Throwable t) { Native.ready = false; }
        }
    }

    /** Posisi papan dalam piksel layar. */
    public static final class Board {
        public final float x, y, s; // kiri, atas, sisi satu kotak
        public Board(float x, float y, float s) { this.x = x; this.y = y; this.s = s; }
    }

    // ---------- Deteksi papan ----------
    private static float[] shrink(int[] g, int w, int h, int nw, int nh) {
        float[] o = new float[nw * nh];
        for (int y = 0; y < nh; y++) {
            int y0 = y * h / nh, y1 = Math.max(y0 + 1, (y + 1) * h / nh);
            for (int x = 0; x < nw; x++) {
                int x0 = x * w / nw, x1 = Math.max(x0 + 1, (x + 1) * w / nw);
                int sum = 0;
                for (int j = y0; j < y1; j++) for (int i = x0; i < x1; i++) sum += g[j * w + i];
                o[y * nw + x] = sum / (float) ((y1 - y0) * (x1 - x0));
            }
        }
        return o;
    }

    private static float peak(float[] a, float pos) {
        int i = Math.round(pos);
        float m = 0;
        for (int k = Math.max(0, i - 1); k <= Math.min(a.length - 1, i + 1); k++) m = Math.max(m, a[k]);
        return m;
    }

    private static float lines(float[] a, float o, float s) {
        float v = 0;
        for (int k = 1; k < 8; k++) v += peak(a, o + k * s);
        for (int k = 0; k < 8; k++) v -= a[Math.min(a.length - 1, Math.round(o + (k + .5f) * s))];
        return v;
    }

    private static float median(float[] v, int n) {
        float[] c = Arrays.copyOf(v, n);
        Arrays.sort(c);
        return (c[(n - 1) / 2] + c[n / 2]) / 2;
    }

    /** Nilai pola kotak-kotak: {proporsi kotak yang konsisten, skor}. */
    private static float[] checker(float[] g, int w, int h, float x0, float y0, float s) {
        float[][] v = new float[2][32];
        int[] n = new int[2];
        float[] q = new float[4];
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) {
            for (int k = 0; k < 4; k++) {
                int x = (int) (x0 + (c + ((k & 1) == 0 ? .09f : .91f)) * s);
                int y = (int) (y0 + (r + ((k & 2) == 0 ? .09f : .91f)) * s);
                q[k] = g[Math.max(0, Math.min(h - 1, y)) * w + Math.max(0, Math.min(w - 1, x))];
            }
            int par = (r + c) & 1;
            v[par][n[par]++] = median(q, 4);
        }
        float m0 = median(v[0], 32), m1 = median(v[1], 32), diff = Math.abs(m0 - m1);
        if (diff < 14) return new float[]{0, 0};
        int ok = 0;
        for (int i = 0; i < 32; i++) {
            if (Math.abs(v[0][i] - m0) < diff * .4f) ok++;
            if (Math.abs(v[1][i] - m1) < diff * .4f) ok++;
        }
        float frac = ok / 64f;
        return new float[]{frac, frac * frac * frac * Math.min(diff, 50)};
    }

    private static float[] profileX(float[] g, int w, int y0, int y1) {
        float[] a = new float[w];
        for (int y = y0; y < y1; y++) for (int x = 1; x < w; x++)
            a[x] += Math.min(40, Math.abs(g[y * w + x] - g[y * w + x - 1]));
        return a;
    }

    private static float[] profileY(float[] g, int w, int h, int x0, int x1) {
        float[] a = new float[h];
        for (int y = 1; y < h; y++) for (int x = x0; x < x1; x++)
            a[y] += Math.min(40, Math.abs(g[y * w + x] - g[(y - 1) * w + x]));
        return a;
    }

    /** Cari papan 8x8 di layar; null bila tidak ada. */
    public static Board detect(int[] gray, int w, int h) {
        if (Native.ready) {
            try {
                float[] r = Native.nDetect(gray, w, h);
                if (r != null) return r.length == 3 ? new Board(r[0], r[1], r[2]) : null;
            } catch (Throwable t) { /* pakai Java */ }
        }
        int nw = 360, nh = Math.round(h * 360f / w);
        float[] g = shrink(gray, w, h, nw, nh);
        float[] px = profileX(g, nw, 0, nh);
        List<float[]> cand = new ArrayList<>(); // skor, x, s
        for (float s = nw * .07f; s <= nw / 8f + .01f; s += .25f) {
            float best = -1e9f, bx = 0, second = -1e9f, sx = 0;
            for (int x = 0; x + 8 * s <= nw + 1; x++) {
                float v = lines(px, x, s);
                if (v > best) {
                    if (x - bx > s / 2) { second = best; sx = bx; }
                    best = v; bx = x;
                } else if (v > second && x - bx > s / 2) { second = v; sx = x; }
            }
            if (best > -1e9f) cand.add(new float[]{best, bx, s});
            if (second > -1e9f) cand.add(new float[]{second, sx, s});
        }
        // selalu coba juga papan selebar layar
        for (float m = 0; m <= 16; m += 2) cand.add(new float[]{Float.MAX_VALUE, m, (nw - 2 * m) / 8f});
        cand.sort((a, b) -> Float.compare(b[0], a[0]));
        float bestScore = 0, bestFrac = 0, bx = 0, by = 0, bs = 0;
        for (int i = 0; i < Math.min(60, cand.size()); i++) {
            float x = cand.get(i)[1], s = cand.get(i)[2];
            float[] py = profileY(g, nw, nh, (int) x, Math.min(nw, (int) (x + 8 * s)));
            float[] top = {-1e9f, -1e9f, -1e9f, -1e9f};
            int[] ty = new int[4];
            for (int y = 0; y + 8 * s <= nh; y++) {
                float v = lines(py, y, s) + .5f * (peak(py, y) + peak(py, y + 8 * s));
                for (int k = 0; k < 4; k++) if (v > top[k]) {
                    for (int j = 3; j > k; j--) { top[j] = top[j - 1]; ty[j] = ty[j - 1]; }
                    top[k] = v; ty[k] = y; break;
                }
            }
            for (int k = 0; k < 4; k++) {
                if (top[k] <= -1e9f) continue;
                float[] c = checker(g, nw, nh, x, ty[k], s);
                // papan lebih besar didahulukan bila polanya sama bagus
                float score = c[1] * (1 + s / nw);
                if (score > bestScore) { bestScore = score; bestFrac = c[0]; bx = x; by = ty[k]; bs = s; }
            }
        }
        if (bestFrac < .72f) return null;
        return refine(gray, w, h, bx * w / nw, by * w / nw, bs * w / nw);
    }

    /** Haluskan posisi pada resolusi asli. */
    private static Board refine(int[] gray, int w, int h, float x, float y, float s) {
        float[] g = new float[w * h];
        for (int i = 0; i < g.length; i++) g[i] = gray[i];
        float r = w / 360f + 1;
        float[] px = profileX(g, w, Math.max(0, (int) y), Math.min(h, (int) (y + 8 * s)));
        float[] py = profileY(g, w, h, Math.max(0, (int) x), Math.min(w, (int) (x + 8 * s)));
        float[] a = fit(px, x, s, r), b = fit(py, y, s, r);
        float ns = (a[1] + b[1]) / 2;
        return new Board(a[0] + 4 * (a[1] - ns), b[0] + 4 * (b[1] - ns), ns);
    }

    private static float[] fit(float[] a, float o, float s, float r) {
        float best = -1, bo = o, bs = s;
        for (float ds = -r * .6f; ds <= r * .6f; ds += .2f)
            for (float d = -r * 2.5f; d <= r * 2.5f; d += .5f) {
                float v = 0;
                for (int k = 1; k < 8; k++) {
                    int i = Math.round(o + d + k * (s + ds));
                    if (i >= 0 && i < a.length) v += a[i];
                }
                if (v > best) { best = v; bo = o + d; bs = s + ds; }
            }
        return new float[]{bo, bs};
    }

    /** Apakah papan yang tersimpan masih ada di tempatnya. */
    public static boolean present(int[] gray, int w, int h, Board b) {
        if (Native.ready) {
            try { return Native.nPresent(gray, w, h, b.x, b.y, b.s); } catch (Throwable t) { /* pakai Java */ }
        }
        float[] g = new float[w * h];
        for (int i = 0; i < g.length; i++) g[i] = gray[i];
        return checker(g, w, h, b.x, b.y, b.s)[0] >= .72f;
    }

    // ---------- Pengenalan bidak ----------
    private static float[] cell(int[] g, int w, int h, float x0, float y0, float s) {
        float[] o = new float[1024];
        float st = s / 32f;
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
            float ax = x0 + x * st, bx = ax + st, ay = y0 + y * st, by = ay + st, sum = 0, area = 0;
            for (int j = (int) Math.floor(ay); j < by; j++) for (int i = (int) Math.floor(ax); i < bx; i++) {
                float wt = (Math.min(bx, i + 1) - Math.max(ax, i)) * (Math.min(by, j + 1) - Math.max(ay, j));
                if (wt <= 0) continue;
                sum += wt * g[Math.max(0, Math.min(h - 1, j)) * w + Math.max(0, Math.min(w - 1, i))];
                area += wt;
            }
            o[y * 32 + x] = sum / area / 255f;
        }
        return o;
    }

    private static float[] conv(float[] in, int n, int ci, int co, float[] k, float[] b) {
        float[] o = new float[n * n * co];
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            int oi = (y * n + x) * co;
            System.arraycopy(b, 0, o, oi, co);
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int yy = y + dy, xx = x + dx;
                if (yy < 0 || yy >= n || xx < 0 || xx >= n) continue;
                for (int i = 0; i < ci; i++) {
                    float v = in[(yy * n + xx) * ci + i];
                    int ki = (((dy + 1) * 3 + dx + 1) * ci + i) * co;
                    for (int c = 0; c < co; c++) o[oi + c] += v * k[ki + c];
                }
            }
            for (int c = 0; c < co; c++) if (o[oi + c] < 0) o[oi + c] = 0;
        }
        return o;
    }

    private static float[] pool(float[] in, int n, int ch) {
        int m = n / 2;
        float[] o = new float[m * m * ch];
        for (int y = 0; y < m; y++) for (int x = 0; x < m; x++) for (int c = 0; c < ch; c++) {
            int i = (2 * y * n + 2 * x) * ch + c;
            o[(y * m + x) * ch + c] = Math.max(Math.max(in[i], in[i + ch]), Math.max(in[i + n * ch], in[i + n * ch + ch]));
        }
        return o;
    }

    private static float[] dense(float[] in, float[] w, float[] b) {
        float[] o = b.clone();
        for (int i = 0; i < in.length; i++) if (in[i] != 0)
            for (int j = 0; j < o.length; j++) o[j] += in[i] * w[i * o.length + j];
        return o;
    }

    /** Petak kosong: bagian tengah rata (tanpa gambar bidak). */
    private static boolean flat(float[] c) {
        float mn = 9f, mx = -9f;
        for (int y = 8; y < 24; y++) for (int x = 8; x < 24; x++) {
            float v = c[y * 32 + x];
            if (v < mn) mn = v;
            if (v > mx) mx = v;
        }
        return mx - mn < 0.05f;
    }

    private float[] probs(float[] c) {
        float[] ring = new float[256];
        int n = 0;
        for (int y : new int[]{0, 1, 30, 31}) for (int x = 0; x < 32; x++) ring[n++] = c[y * 32 + x];
        for (int y = 0; y < 32; y++) for (int x : new int[]{0, 1, 30, 31}) ring[n++] = c[y * 32 + x];
        float bg = median(ring, 256);
        float[] in = new float[2048];
        for (int i = 0; i < 1024; i++) { in[2 * i] = c[i] - .5f; in[2 * i + 1] = c[i] - bg; }
        float[] a = pool(conv(in, 32, 2, 8, p[0], p[1]), 32, 8);
        a = pool(conv(a, 16, 8, 16, p[2], p[3]), 16, 16);
        a = pool(conv(a, 8, 16, 32, p[4], p[5]), 8, 32);
        a = dense(a, p[6], p[7]);
        for (int i = 0; i < a.length; i++) if (a[i] < 0) a[i] = 0;
        a = dense(a, p[8], p[9]);
        float mx = a[0];
        for (int i = 1; i < 13; i++) if (a[i] > mx) mx = a[i];
        float sum = 0;
        for (int i = 0; i < 13; i++) { a[i] = (float) Math.exp(a[i] - mx); sum += a[i]; }
        for (int i = 0; i < 13; i++) a[i] /= sum;
        return a;
    }

    /** Kenali satu petak: petak rata = kosong; selain itu 3 sampel sedikit bergeser, hasilnya digabung. */
    private char classifyAt(int[] g, int w, int h, float x0, float y0, float s) {
        float[] c = cell(g, w, h, x0, y0, s);
        if (flat(c)) return '.';
        float[] pr = probs(c);
        float j = s / 64f;
        float[] p1 = probs(cell(g, w, h, x0 + j, y0 + j, s));
        float[] p2 = probs(cell(g, w, h, x0 - j, y0 - j, s));
        int best = 0;
        float bv = -1;
        for (int i = 0; i < 13; i++) {
            float v = 2 * pr[i] + p1[i] + p2[i];
            if (v > bv) { bv = v; best = i; }
        }
        return CLS.charAt(best);
    }

    private static char[][] nativeRead(int[] g, int w, int h, Board b, boolean[] mask, char[][] prev) {
        try {
            char[] pv = null;
            if (prev != null) {
                pv = new char[64];
                for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) pv[r * 8 + c] = prev[r][c];
            }
            char[] r = Native.nRead(g, w, h, b.x, b.y, b.s, mask, pv);
            if (r == null || r.length != 64) return null;
            char[][] o = new char[8][8];
            for (int i = 0; i < 64; i++) o[i / 8][i % 8] = r[i];
            return o;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Hasil baca [baris gambar][kolom gambar]. */
    public char[][] read(int[] gray, int w, int h, Board b) {
        if (Native.ready) {
            char[][] nr = nativeRead(gray, w, h, b, null, null);
            if (nr != null) return nr;
        }
        char[][] o = new char[8][8];
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++)
            o[r][c] = classifyAt(gray, w, h, b.x + c * b.s, b.y + r * b.s, b.s);
        return o;
    }

    /** Baca ulang hanya petak yang berubah (mask[r*8+c]); sisanya disalin dari hasil sebelumnya. */
    public char[][] readMasked(int[] gray, int w, int h, Board b, boolean[] mask, char[][] prev) {
        if (Native.ready) {
            char[][] nr = nativeRead(gray, w, h, b, mask, prev);
            if (nr != null) return nr;
        }
        char[][] o = new char[8][8];
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++)
            o[r][c] = mask[r * 8 + c] ? classifyAt(gray, w, h, b.x + c * b.s, b.y + r * b.s, b.s) : prev[r][c];
        return o;
    }

    // ---------- Aturan ----------
    /** Tebak warna di bawah dari letak rata-rata bidak & raja. */
    public static boolean whiteAtBottom(char[][] g) {
        float w = 0, b = 0;
        int nw = 0, nb = 0;
        for (int r = 0; r < 8; r++) for (char ch : g[r]) {
            if (ch == '.') continue;
            int k = Character.toUpperCase(ch) == 'P' ? 3 : Character.toUpperCase(ch) == 'K' ? 2 : 1;
            if (Character.isUpperCase(ch)) { w += r * k; nw += k; } else { b += r * k; nb += k; }
        }
        return nw == 0 || nb == 0 || w / nw >= b / nb;
    }

    public static char[][] rotate(char[][] g) {
        char[][] o = new char[8][8];
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) o[7 - r][7 - c] = g[r][c];
        return o;
    }

    private static boolean at(char[][] g, int r, int c, char p) {
        return r >= 0 && r < 8 && c >= 0 && c < 8 && g[r][c] == p;
    }

    /** Apakah raja warna itu sedang diserang. g[0] = rank 8. */
    public static boolean inCheck(char[][] g, boolean white) {
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) {
            if (g[r][c] != (white ? 'K' : 'k')) continue;
            int pr = white ? r - 1 : r + 1;
            char P = white ? 'p' : 'P', N = white ? 'n' : 'N', K = white ? 'k' : 'K',
                 B = white ? 'b' : 'B', R = white ? 'r' : 'R', Q = white ? 'q' : 'Q';
            if (at(g, pr, c - 1, P) || at(g, pr, c + 1, P)) return true;
            int[][] kn = {{1,2},{2,1},{-1,2},{-2,1},{1,-2},{2,-1},{-1,-2},{-2,-1}};
            for (int[] d : kn) if (at(g, r + d[0], c + d[1], N)) return true;
            for (int dr = -1; dr <= 1; dr++) for (int dc = -1; dc <= 1; dc++) {
                if (dr == 0 && dc == 0) continue;
                if (at(g, r + dr, c + dc, K)) return true;
                int y = r + dr, x = c + dc;
                while (y >= 0 && y < 8 && x >= 0 && x < 8) {
                    char q = g[y][x];
                    if (q != '.') {
                        if (q == Q || q == ((dr != 0 && dc != 0) ? B : R)) return true;
                        break;
                    }
                    y += dr; x += dc;
                }
            }
        }
        return false;
    }

    /** null jika posisi sah, selain itu alasannya. */
    public static String problem(char[][] g) {
        int K = 0, k = 0, P = 0, p = 0, W = 0, B = 0;
        for (int r = 0; r < 8; r++) for (char ch : g[r]) {
            if (ch == 'K') K++;
            if (ch == 'k') k++;
            if (ch == 'P') P++;
            if (ch == 'p') p++;
            if (ch != '.') { if (Character.isUpperCase(ch)) W++; else B++; }
            if ((r == 0 || r == 7) && (ch == 'p' || ch == 'P')) return "pion di baris ujung";
        }
        if (K != 1) return "raja putih terbaca " + K;
        if (k != 1) return "raja hitam terbaca " + k;
        if (P > 8 || p > 8 || W > 16 || B > 16) return "bidak terlalu banyak";
        if (inCheck(g, true) && inCheck(g, false)) return "kedua raja skak";
        return null;
    }

    public static String fen(char[][] g) {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < 8; r++) {
            int e = 0;
            for (char ch : g[r]) {
                if (ch == '.') { e++; continue; }
                if (e > 0) { sb.append(e); e = 0; }
                sb.append(ch);
            }
            if (e > 0) sb.append(e);
            if (r < 7) sb.append('/');
        }
        return sb.toString();
    }

    public static String castling(char[][] g) {
        String s = "";
        if (g[7][4] == 'K') { if (g[7][7] == 'R') s += "K"; if (g[7][0] == 'R') s += "Q"; }
        if (g[0][4] == 'k') { if (g[0][7] == 'r') s += "k"; if (g[0][0] == 'r') s += "q"; }
        return s.isEmpty() ? "-" : s;
    }
}

package com.catur.overlay;

import java.io.*;

/** Fasad tipis ke inti Rust: deteksi papan, pengenalan bidak (CNN), dan aturan posisi. Semua logika ada di native/. */
public final class Vision {
    public static final String CLS = ".PNBRQKpnbrqk";

    public Vision(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] tmp = new byte[65536];
        int rd;
        while ((rd = in.read(tmp)) > 0) bo.write(tmp, 0, rd);
        in.close();
        if (!Native.ok) throw new IOException("libcaturfast tidak termuat");
        if (!Native.ready) Native.ready = Native.nInit(bo.toByteArray());
        if (!Native.ready) throw new IOException("model.bin tidak valid");
    }

    /** Posisi papan dalam piksel layar. */
    public static final class Board {
        public final float x, y, s; // kiri, atas, sisi satu kotak
        public Board(float x, float y, float s) { this.x = x; this.y = y; this.s = s; }
    }

    // ---------- konversi papan <-> String 64 karakter ----------
    static String str(char[][] g) {
        char[] o = new char[64];
        for (int r = 0; r < 8; r++) System.arraycopy(g[r], 0, o, r * 8, 8);
        return new String(o);
    }

    static char[][] grid(String s) {
        char[][] o = new char[8][8];
        for (int i = 0; i < 64; i++) o[i / 8][i % 8] = s.charAt(i);
        return o;
    }

    private static char[][] empty() {
        char[][] o = new char[8][8];
        for (char[] row : o) java.util.Arrays.fill(row, '.');
        return o;
    }

    private static char[][] nativeRead(int[] g, int w, int h, Board b, boolean[] mask, char[][] prev) {
        try {
            char[] pv = null;
            if (prev != null) {
                pv = new char[64];
                for (int r = 0; r < 8; r++) System.arraycopy(prev[r], 0, pv, r * 8, 8);
            }
            char[] r = Native.nRead(g, w, h, b.x, b.y, b.s, mask, pv);
            if (r == null || r.length != 64) return empty();
            char[][] o = new char[8][8];
            for (int i = 0; i < 64; i++) o[i / 8][i % 8] = r[i];
            return o;
        } catch (Throwable t) {
            return empty();
        }
    }

    // ---------- deteksi & pembacaan (Rust) ----------
    public static Board detect(int[] gray, int w, int h) {
        float[] r = Native.nDetect(gray, w, h);
        return (r == null || r.length < 3) ? null : new Board(r[0], r[1], r[2]);
    }

    public static boolean present(int[] gray, int w, int h, Board b) {
        return Native.nPresent(gray, w, h, b.x, b.y, b.s);
    }

    /** Hasil baca [baris gambar][kolom gambar]. */
    public char[][] read(int[] gray, int w, int h, Board b) {
        return nativeRead(gray, w, h, b, null, null);
    }

    /** Baca ulang hanya petak yang berubah (mask[r*8+c]); sisanya disalin dari hasil sebelumnya. */
    public char[][] readMasked(int[] gray, int w, int h, Board b, boolean[] mask, char[][] prev) {
        return nativeRead(gray, w, h, b, mask, prev);
    }

    // ---------- aturan (Rust) ----------
    public static boolean whiteAtBottom(char[][] g) { return Native.nWhiteAtBottom(str(g)); }

    public static char[][] rotate(char[][] g) {
        String r = Native.nRotate(str(g));
        return r == null ? g : grid(r);
    }

    public static boolean inCheck(char[][] g, boolean white) { return Native.nInCheck(str(g), white); }

    /** null jika posisi sah, selain itu alasannya. */
    public static String problem(char[][] g) { return Native.nProblem(str(g)); }

    public static String fen(char[][] g) {
        String r = Native.nFen(str(g));
        return r == null ? "" : r;
    }

    public static String castling(char[][] g) {
        String r = Native.nCastling(str(g));
        return r == null ? "-" : r;
    }
}

package com.catur.overlay;

/** Fasad tipis ke aturan catur di Rust (native/src/chess.rs). g[0] = rank 8. */
public final class Rules {
    /**
     * Bandingkan hasil baca dengan posisi sebelumnya. Jika hanya beda 1 petak dari posisi sebelumnya
     * atau dari satu-satunya langkah sah yang cocok, anggap salah baca dan perbaiki.
     * Mengembalikan objek `read` yang sama jika tidak ada perubahan.
     */
    public static char[][] snap(char[][] prev, char[][] read) {
        if (prev == null) return read;
        String rs = Vision.str(read);
        String r = Native.nSnap(Vision.str(prev), rs);
        if (r == null || r.equals(rs)) return read;
        return Vision.grid(r);
    }

    /** Terapkan langkah UCI (mis. e2e4, e1g1, e7e8q) pada salinan papan. Mengurus rokade, en passant, promosi. */
    public static char[][] applyUci(char[][] g, String uci) {
        if (uci == null || uci.length() < 4) return null;
        String r = Native.nApplyUci(Vision.str(g), uci);
        return r == null ? null : Vision.grid(r);
    }
}

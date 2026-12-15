package com.catur.overlay;

import java.util.*;

/** Aturan langkah sah (tanpa hak rokade & en passant) untuk membenarkan salah baca bidak. g[0] = rank 8. */
public final class Rules {
    private static final int[][] KN = {{1,2},{2,1},{-1,2},{-2,1},{1,-2},{2,-1},{-1,-2},{-2,-1}};
    private static final int[][] DIAG = {{1,1},{1,-1},{-1,1},{-1,-1}};
    private static final int[][] ORTH = {{1,0},{-1,0},{0,1},{0,-1}};

    private static boolean in(int r, int c) { return r >= 0 && r < 8 && c >= 0 && c < 8; }

    private static char[][] copy(char[][] g) {
        char[][] n = new char[8][];
        for (int i = 0; i < 8; i++) n[i] = g[i].clone();
        return n;
    }

    /** Semua posisi hasil satu langkah sah oleh warna itu. */
    public static List<char[][]> successors(char[][] g, boolean white) {
        List<char[][]> out = new ArrayList<>();
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) {
            char p = g[r][c];
            if (p == '.' || Character.isUpperCase(p) != white) continue;
            switch (Character.toUpperCase(p)) {
                case 'P': {
                    int d = white ? -1 : 1, start = white ? 6 : 1, last = white ? 0 : 7;
                    int r2 = r + d;
                    if (in(r2, c) && g[r2][c] == '.') {
                        pawnTo(out, g, r, c, r2, c, p, white, r2 == last);
                        if (r == start && g[r + 2 * d][c] == '.') addMove(out, g, r, c, r + 2 * d, c, p, white);
                    }
                    for (int dc = -1; dc <= 1; dc += 2) {
                        int c2 = c + dc;
                        if (in(r2, c2) && g[r2][c2] != '.' && Character.isUpperCase(g[r2][c2]) != white)
                            pawnTo(out, g, r, c, r2, c2, p, white, r2 == last);
                    }
                    break;
                }
                case 'N':
                    for (int[] d : KN) step(out, g, r, c, r + d[0], c + d[1], p, white);
                    break;
                case 'K':
                    for (int dr = -1; dr <= 1; dr++) for (int dc = -1; dc <= 1; dc++)
                        if (dr != 0 || dc != 0) step(out, g, r, c, r + dr, c + dc, p, white);
                    castle(out, g, r, c, white);
                    break;
                case 'B': slide(out, g, r, c, DIAG, p, white); break;
                case 'R': slide(out, g, r, c, ORTH, p, white); break;
                case 'Q': slide(out, g, r, c, DIAG, p, white); slide(out, g, r, c, ORTH, p, white); break;
            }
        }
        return out;
    }

    private static void pawnTo(List<char[][]> out, char[][] g, int r, int c, int r2, int c2, char p, boolean white, boolean promo) {
        if (!promo) { addMove(out, g, r, c, r2, c2, p, white); return; }
        for (char q : "QRBN".toCharArray()) addMove(out, g, r, c, r2, c2, white ? q : Character.toLowerCase(q), white);
    }

    private static void addMove(List<char[][]> out, char[][] g, int r, int c, int r2, int c2, char np, boolean white) {
        char[][] n = copy(g);
        n[r2][c2] = np;
        n[r][c] = '.';
        if (!Vision.inCheck(n, white)) out.add(n);
    }

    private static void step(List<char[][]> out, char[][] g, int r, int c, int r2, int c2, char p, boolean white) {
        if (!in(r2, c2)) return;
        char t = g[r2][c2];
        if (t != '.' && Character.isUpperCase(t) == white) return;
        addMove(out, g, r, c, r2, c2, p, white);
    }

    private static void slide(List<char[][]> out, char[][] g, int r, int c, int[][] dirs, char p, boolean white) {
        for (int[] d : dirs) {
            int y = r + d[0], x = c + d[1];
            while (in(y, x)) {
                char t = g[y][x];
                if (t == '.') addMove(out, g, r, c, y, x, p, white);
                else { if (Character.isUpperCase(t) != white) addMove(out, g, r, c, y, x, p, white); break; }
                y += d[0]; x += d[1];
            }
        }
    }

    private static void castle(List<char[][]> out, char[][] g, int r, int c, boolean white) {
        int home = white ? 7 : 0;
        if (r != home || c != 4) return;
        char rook = white ? 'R' : 'r';
        if (Vision.inCheck(g, white)) return;
        if (g[r][7] == rook && g[r][5] == '.' && g[r][6] == '.' && safe(g, r, 5, white)) {
            char[][] n = copy(g);
            n[r][4] = '.'; n[r][7] = '.'; n[r][6] = g[r][4]; n[r][5] = rook;
            if (!Vision.inCheck(n, white)) out.add(n);
        }
        if (g[r][0] == rook && g[r][1] == '.' && g[r][2] == '.' && g[r][3] == '.' && safe(g, r, 3, white)) {
            char[][] n = copy(g);
            n[r][4] = '.'; n[r][0] = '.'; n[r][2] = g[r][4]; n[r][3] = rook;
            if (!Vision.inCheck(n, white)) out.add(n);
        }
    }

    private static boolean safe(char[][] g, int r, int c, boolean white) {
        char[][] n = copy(g);
        n[r][c] = n[r][4]; n[r][4] = '.';
        return !Vision.inCheck(n, white);
    }

    private static int dist(char[][] a, char[][] b) {
        int n = 0;
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) if (a[r][c] != b[r][c]) n++;
        return n;
    }

    /**
     * Bandingkan hasil baca dengan posisi sebelumnya. Jika hasil baca hanya beda 1 petak dari
     * posisi sebelumnya atau dari satu-satunya langkah sah yang cocok, anggap itu salah baca dan perbaiki.
     */
    public static char[][] snap(char[][] prev, char[][] read) {
        if (prev == null) return read;
        int d0 = dist(prev, read);
        if (d0 == 0) return read;
        if (d0 == 1) return prev;
        char[][] best = null;
        int cands = 0;
        for (int w = 0; w < 2; w++) {
            for (char[][] s : successors(prev, w == 0)) {
                int d = dist(s, read);
                if (d == 0) return read;
                if (d == 1) { best = s; cands++; }
            }
        }
        return cands == 1 ? best : read;
    }

    /** Terapkan langkah UCI (mis. e2e4, e1g1, e7e8q) pada salinan papan. Mengurus rokade, en passant dan promosi. */
    public static char[][] applyUci(char[][] g, String uci) {
        if (uci == null || uci.length() < 4) return null;
        int f1 = uci.charAt(0) - 'a', r1 = 8 - (uci.charAt(1) - '0');
        int f2 = uci.charAt(2) - 'a', r2 = 8 - (uci.charAt(3) - '0');
        if (!in(r1, f1) || !in(r2, f2)) return null;
        char[][] n = copy(g);
        char p = n[r1][f1];
        if (p == '.') return null;
        char up = Character.toUpperCase(p);
        if (up == 'P' && f1 != f2 && n[r2][f2] == '.') n[r1][f2] = '.'; // en passant
        if (up == 'K' && Math.abs(f2 - f1) == 2) { // rokade
            int rf = f2 > f1 ? 7 : 0, rt = f2 > f1 ? 5 : 3;
            n[r1][rt] = n[r1][rf]; n[r1][rf] = '.';
        }
        n[r1][f1] = '.';
        if (uci.length() >= 5 && up == 'P') {
            char q = uci.charAt(4);
            p = Character.isUpperCase(p) ? Character.toUpperCase(q) : Character.toLowerCase(q);
        }
        n[r2][f2] = p;
        return n;
    }
}

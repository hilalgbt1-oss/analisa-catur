package com.catur.overlay;

import java.nio.ByteBuffer;

/** Jembatan ke inti Rust (libcaturfast.so): vision, aturan catur, piksel, bot GD. */
public final class Native {
    /** Library berhasil dimuat. */
    public static volatile boolean ok = false;
    /** Model CNN sudah dimuat di sisi Rust (vision native siap). */
    public static volatile boolean ready = false;

    static {
        try {
            System.loadLibrary("caturfast");
            ok = nVersion() > 0;
        } catch (Throwable t) {
            ok = false;
        }
    }

    public static native int nVersion();
    public static native boolean nInit(byte[] model);
    /** null = error (pakai Java); array kosong = tidak ada papan; selain itu {x, y, s}. */
    public static native float[] nDetect(int[] gray, int w, int h);
    public static native boolean nPresent(int[] gray, int w, int h, float x, float y, float s);
    /** char[64] (baris demi baris) atau null jika gagal. mask/prev boleh null. */
    public static native char[] nRead(int[] gray, int w, int h, float x, float y, float s, boolean[] mask, char[] prev);
    /** Isi out dengan kecerahan area (x0,y0,w,h) dari buffer RGBA langsung. */
    public static native boolean nGray(ByteBuffer buf, int rowStride, int pixelStride, int imgW, int imgH, int x0, int y0, int w, int h, int[] out);
    /** Rasio piksel gelap di zona bot GD (x10000), -1 bila gagal. */
    public static native int nGdRatio(ByteBuffer buf, int rowStride, int pixelStride, int w, int h, int x0, int x1, int y0, int y1, int by0, int by1);

    // ---- aturan catur (papan = String 64 karakter, baris demi baris, huruf besar = putih, '.' = kosong) ----
    public static native boolean nWhiteAtBottom(String g);
    public static native String nRotate(String g);
    public static native boolean nInCheck(String g, boolean white);
    /** null jika posisi sah, selain itu alasannya. */
    public static native String nProblem(String g);
    public static native String nFen(String g);
    public static native String nCastling(String g);
    /** prev boleh null. Mengembalikan posisi yang sudah dibetulkan. */
    public static native String nSnap(String prev, String read);
    public static native String nApplyUci(String g, String uci);
}

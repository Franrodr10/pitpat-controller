package com.stroexd.hsdecktracker.core.vision;

/** Solo para compilar: la de verdad está en el APK original (nombres de campo tal como quedan en la 1.5.0). */
public final class OcrFrame {
    public final long a;
    public final java.util.List<OcrLine> b;
    public final float c;

    public OcrFrame(long timestamp, java.util.List<OcrLine> lines, float aspect) {
        a = timestamp; b = lines; c = aspect;
    }
}

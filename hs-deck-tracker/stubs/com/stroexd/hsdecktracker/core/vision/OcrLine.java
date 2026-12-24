package com.stroexd.hsdecktracker.core.vision;

/** Solo para compilar: la de verdad está en el APK original. */
public final class OcrLine {
    public final String a;
    public final float b, c, d, e;

    public OcrLine(String text, float left, float top, float right, float bottom) {
        a = text; b = left; c = top; d = right; e = bottom;
    }
}

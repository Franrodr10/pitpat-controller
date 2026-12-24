package android.view;
import java.util.*;
public interface WindowManager {
    void addView(View v, ViewGroup.LayoutParams p); void updateViewLayout(View v, ViewGroup.LayoutParams p); void removeView(View v);
    Display getDefaultDisplay(); WindowMetrics getMaximumWindowMetrics();
    class Fake implements WindowManager {
        public static int W = 2400, H = 1080;
        public final Map<View, LayoutParams> shown = Collections.synchronizedMap(new LinkedHashMap<>());
        public void addView(View v, ViewGroup.LayoutParams p) { if (shown.containsKey(v)) throw new IllegalStateException("ya estaba"); v.w = p.width; v.h = p.height; shown.put(v, (LayoutParams) p); }
        public void updateViewLayout(View v, ViewGroup.LayoutParams p) { if (!shown.containsKey(v)) throw new IllegalStateException("no estaba"); v.w = p.width; v.h = p.height; }
        public void removeView(View v) { if (shown.remove(v) == null) throw new IllegalStateException("no estaba"); }
        public Display getDefaultDisplay() { return new Display(); }
        public WindowMetrics getMaximumWindowMetrics() { return new WindowMetrics(); }
    }
    class LayoutParams extends ViewGroup.LayoutParams {
        public int x, y, gravity, flags, type, layoutInDisplayCutoutMode; public float alpha = 1;
        public LayoutParams(int w, int h, int t, int f, int px) { width = w; height = h; type = t; flags = f; }
    }
}

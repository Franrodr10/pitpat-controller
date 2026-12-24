package android.view;
public class View {
    public int w, h; public View(android.content.Context c) {}
    public void invalidate() {} public final int getWidth() { return w; } public final int getHeight() { return h; }
    protected void onDraw(android.graphics.Canvas c) {}
    public void paintTo(android.graphics.Canvas c) { onDraw(c); }
}

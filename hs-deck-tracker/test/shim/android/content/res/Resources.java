package android.content.res;
public class Resources {
    static final Resources R = new Resources();
    public static Resources getSystem() { return R; }
    public Configuration getConfiguration() { return new Configuration(); }
    public android.util.DisplayMetrics getDisplayMetrics() { return new android.util.DisplayMetrics(); }
}

package android.content;
import java.io.File;
public class Context {
    public static File files; public static final java.util.List<Intent> started = new java.util.concurrent.CopyOnWriteArrayList<>();
    public static android.view.WindowManager.Fake windows = new android.view.WindowManager.Fake();
    public File getFilesDir() { return files; }
    public Context getApplicationContext() { return this; }
    public String getPackageName() { return "com.tabernatracker.app"; }
    public android.content.res.Resources getResources() { return android.content.res.Resources.getSystem(); }
    public android.content.res.AssetManager getAssets() { return new android.content.res.AssetManager(); }
    public SharedPreferences getSharedPreferences(String n, int m) { return (k, d) -> d; }
    @SuppressWarnings("unchecked") public <T> T getSystemService(Class<T> c) {
        if (c == android.view.WindowManager.class) return (T) windows;
        if (c == android.net.ConnectivityManager.class) return (T) new android.net.ConnectivityManager();
        return null;
    }
    public Object getSystemService(String s) { return null; }
    public void startActivity(Intent i) { started.add(i); }
}

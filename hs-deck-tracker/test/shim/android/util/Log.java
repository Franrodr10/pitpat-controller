package android.util;
public class Log {
    static int p(String l, String t, String m, Throwable e) { System.out.println("[" + l + "/" + t + "] " + m); if (e != null) e.printStackTrace(System.out); errors += l.equals("E") || l.equals("W") ? 1 : 0; return 0; }
    public static int errors = 0;
    public static int e(String t, String m, Throwable e) { return p("E", t, m, e); }
    public static int w(String t, String m, Throwable e) { return p("W", t, m, e); }
    public static int e(String t, String m) { return p("E", t, m, null); }
    public static int w(String t, String m) { return p("W", t, m, null); }
    public static int d(String t, String m) { return 0; }
    public static int i(String t, String m) { return 0; }
    public static boolean isLoggable(String t, int l) { return false; }
    public static int println(int p, String t, String m) { return 0; }
    public static String getStackTraceString(Throwable t) { return "" + t; }
}

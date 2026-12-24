package android.content;
public class Intent {
    public String action; public Class<?> target; public int flags;
    public Intent() {} public Intent(String a) { action = a; } public Intent(Context c, Class<?> t) { target = t; } public Intent(String a, android.net.Uri u) { action = a; }
    public Intent addFlags(int f) { flags |= f; return this; }
}

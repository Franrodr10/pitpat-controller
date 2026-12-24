package android.os;
import java.util.*; import java.util.concurrent.*;
public class Handler {
    static final ScheduledExecutorService T = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "main-android"); t.setDaemon(true); return t; });
    final Map<Runnable, List<ScheduledFuture<?>>> pending = new ConcurrentHashMap<>();
    public Handler(Looper l) {}
    public boolean post(Runnable r) { return postDelayed(r, 0); }
    public boolean postDelayed(Runnable r, long d) {
        ScheduledFuture<?> f = T.schedule(() -> { try { r.run(); } catch (Throwable e) { e.printStackTrace(System.out); android.util.Log.errors++; } }, d, TimeUnit.MILLISECONDS);
        pending.computeIfAbsent(r, k -> new CopyOnWriteArrayList<>()).add(f); return true;
    }
    public void removeCallbacks(Runnable r) { List<ScheduledFuture<?>> l = pending.remove(r); if (l != null) for (ScheduledFuture<?> f : l) f.cancel(false); }
    public static void settle() throws Exception { T.submit(() -> {}).get(); }
}

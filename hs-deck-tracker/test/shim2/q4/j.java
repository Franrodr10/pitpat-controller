package q4;
/** Solo en la prueba: la cola de corrutinas (LockFreeTaskQueue) se queda en bucle al pasarla a Java; en Android es la del APK. */
public class j {
    private final java.util.concurrent.ConcurrentLinkedQueue<Object> q = new java.util.concurrent.ConcurrentLinkedQueue<>();
    public final boolean a(Runnable r) { return q.add(r); }
    public final void b() {}
    public final int c() { return q.size(); }
    public final Object d() { return q.poll(); }
}

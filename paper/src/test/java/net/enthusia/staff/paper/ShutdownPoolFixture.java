package net.enthusia.staff.paper;

import java.util.concurrent.ThreadPoolExecutor;

/** Use the plugin's own shutdown implementation, not a plain executor, in lifecycle tests. */
public final class ShutdownPoolFixture {
    private ShutdownPoolFixture() { }

    public static ThreadPoolExecutor create(int threads, int capacity) {
        return (ThreadPoolExecutor) BoundedExecutorFactory.create(threads, capacity);
    }
}

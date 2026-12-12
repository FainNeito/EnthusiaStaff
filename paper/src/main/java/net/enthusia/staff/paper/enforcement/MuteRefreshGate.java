package net.enthusia.staff.paper.enforcement;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Lifecycle of this listener's disposable cache reads only. Never put writes in this gate. */
final class MuteRefreshGate implements AutoCloseable {
    private final ExecutorService workers;
    private final Set<Read> pending = new HashSet<>();
    private volatile boolean closed;

    MuteRefreshGate(ExecutorService workers) {
        this.workers = workers;
    }

    void enqueue(Runnable lookup) {
        Read task = new Read(lookup);
        synchronized (this) {
            if (closed) {
                return;
            }
            pending.add(task);
        }
        try {
            workers.execute(task);
        } catch (RuntimeException failure) {
            synchronized (this) {
                pending.remove(task);
            }
            throw failure;
        }
        // close() may have removed the task before execute() admitted it.
        if (closed && workers instanceof ThreadPoolExecutor pool) {
            pool.remove(task);
        }
    }

    <T> void read(Supplier<T> lookup, Consumer<T> publish) {
        if (closed) {
            return;
        }
        T value = lookup.get(); // Never hold the lifecycle monitor during I/O.
        synchronized (this) {
            if (!closed) {
                publish.accept(value);
            }
        }
    }

    @Override
    public void close() {
        List<Read> obsolete;
        synchronized (this) {
            closed = true;
            obsolete = List.copyOf(pending);
            pending.clear();
        }
        if (workers instanceof ThreadPoolExecutor pool) {
            obsolete.forEach(pool::remove);
        }
    }

    private final class Read implements Runnable {
        private final Runnable lookup;

        private Read(Runnable lookup) {
            this.lookup = lookup;
        }

        @Override
        public void run() {
            synchronized (MuteRefreshGate.this) {
                pending.remove(this);
                if (closed) {
                    return;
                }
            }
            lookup.run();
        }
    }
}

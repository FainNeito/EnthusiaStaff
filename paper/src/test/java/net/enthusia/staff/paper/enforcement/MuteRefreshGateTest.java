package net.enthusia.staff.paper.enforcement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.enthusia.staff.paper.audit.StaffActionLogger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MuteRefreshGateTest {
    @TempDir Path directory;

    public interface Probe { }
    public static final class TestCodec implements Probe { }

    private ClassLoader missingProviderArchive() throws Exception {
        String descriptor = "META-INF/services/" + Probe.class.getName();
        Path original = directory.resolve("fixture.jar");
        try (var stream = new ZipOutputStream(Files.newOutputStream(original))) {
            stream.putNextEntry(new ZipEntry(descriptor));
            stream.write((TestCodec.class.getName() + "\n").getBytes(StandardCharsets.UTF_8));
            stream.closeEntry();
        }
        URL resource = URI.create("jar:" + original.toUri() + "!/" + descriptor).toURL();
        Files.move(original, directory.resolve("fixture.jar.bak"));
        return new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Enumeration<URL> findResources(String name) {
                return descriptor.equals(name) ? Collections.enumeration(List.of(resource))
                        : Collections.emptyEnumeration();
            }
        };
    }

    private static ThreadPoolExecutor pool() {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(256));
    }

    @Test
    void missingProviderPathCannotTurnClosedReadsIntoSerialRetriesOrDiscardAQueuedWrite() throws Exception {
        var loader = missingProviderArchive();
        assertThrows(ServiceConfigurationError.class, () -> ServiceLoader.load(Probe.class, loader).findFirst());
        var workers = pool();
        var gate = new MuteRefreshGate(workers);
        var release = new CompletableFuture<Void>();
        var started = new CountDownLatch(1);
        var reads = new AtomicInteger();
        var writes = new AtomicInteger();
        var journal = new StaffActionLogger(Logger.getAnonymousLogger(), workers, () -> null, "fixture", "", directory);
        Runnable lookup = () -> gate.read(() -> {
            reads.incrementAndGet();
            return ServiceLoader.load(Probe.class, loader).findFirst();
        }, ignored -> { });
        try {
            workers.execute(() -> {
                started.countDown();
                release.join();
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            for (int i = 0; i < 255; i++) {
                gate.enqueue(lookup);
            }
            // Like the join path, this accepted task has a write followed by a disposable read.
            workers.execute(() -> {
                journal.recordStaffAction(UUID.randomUUID(), "Example", null, false, true,
                        "control-write", "accepted-before-close");
                writes.incrementAndGet();
                lookup.run();
            });
            assertEquals(256, workers.getQueue().size());
            gate.close();
            assertEquals(1, workers.getQueue().size());
            gate.enqueue(lookup);
            workers.shutdown();
            release.complete(null);
            assertTrue(workers.awaitTermination(3, TimeUnit.SECONDS));
            assertEquals(0, reads.get());
            assertEquals(1, writes.get());
            try (var files = Files.list(directory.resolve("discord-outbox"))) {
                Path record = files.filter(path -> path.toString().endsWith(".jsonl")).findFirst().orElseThrow();
                List<String> lines = Files.readAllLines(record);
                assertEquals(1, lines.size());
                assertTrue(lines.getFirst().contains("accepted-before-close"));
            }
        } finally {
            release.complete(null);
            workers.shutdownNow();
            journal.close();
        }
    }

    @Test
    void aReadAlreadyInFlightCannotRepublishAfterClosure() throws Exception {
        var workers = pool();
        var gate = new MuteRefreshGate(workers);
        var started = new CountDownLatch(1);
        var release = new CompletableFuture<Integer>();
        var publishes = new AtomicInteger();
        try {
            gate.enqueue(() -> gate.read(() -> {
                started.countDown();
                return release.join();
            }, publishes::set));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            gate.close();
            release.complete(42);
            workers.shutdown();
            assertTrue(workers.awaitTermination(2, TimeUnit.SECONDS));
            assertEquals(0, publishes.get());
        } finally {
            release.complete(0);
            workers.shutdownNow();
        }
    }

    @Test
    void closureAffectsOnlyItsOwnReadsAndRejectedAdmissionDoesNotReviveOne() throws Exception {
        var workers = pool();
        var first = new MuteRefreshGate(workers);
        var second = new MuteRefreshGate(workers);
        var publishes = new AtomicInteger();
        try {
            first.close();
            first.close();
            first.enqueue(() -> publishes.set(-1));
            second.enqueue(() -> second.read(() -> 42, publishes::set));
            workers.shutdown();
            assertTrue(workers.awaitTermination(2, TimeUnit.SECONDS));
            assertEquals(42, publishes.get());
            assertThrows(RejectedExecutionException.class, () -> second.enqueue(() -> publishes.set(-1)));
            second.close();
            assertFalse(workers.getQueue().iterator().hasNext());
            assertEquals(42, publishes.get());
        } finally {
            workers.shutdownNow();
        }
    }
}

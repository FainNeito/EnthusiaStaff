package net.enthusia.staff.paper.enforcement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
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
import java.util.Queue;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.enthusia.staff.paper.ShutdownPoolFixture;
import net.enthusia.staff.paper.audit.StaffActionLogger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MuteRefreshGateTest {
    @TempDir Path directory;

    public interface Probe { }
    public static final class FixtureCodec implements Probe { }

    private ClassLoader missingProviderArchive() throws Exception {
        String descriptor = "META-INF/services/" + Probe.class.getName();
        Path original = directory.resolve("fixture.jar");
        try (var stream = new ZipOutputStream(Files.newOutputStream(original))) {
            stream.putNextEntry(new ZipEntry(descriptor));
            stream.write((FixtureCodec.class.getName() + "\n").getBytes(StandardCharsets.UTF_8));
            stream.closeEntry();
        }
        URL resource = URI.create("jar:" + original.toUri() + "!/" + descriptor).toURL();
        Files.move(original, directory.resolve("fixture.jar.bak"));
        return new ClassLoader(Thread.currentThread().getContextClassLoader()) {
            @Override
            protected Enumeration<URL> findResources(String name) {
                return descriptor.equals(name) ? Collections.enumeration(List.of(resource))
                        : Collections.emptyEnumeration();
            }
        };
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void forcedDrainDoesNotRetryMissingProvidersOrDiscardTheAcceptedWrite(boolean guarded) throws Exception {
        var loader = missingProviderArchive();
        assertThrows(ServiceConfigurationError.class, () -> ServiceLoader.load(Probe.class, loader).findFirst());
        var workers = ShutdownPoolFixture.create(4, 256);
        var gate = new MuteRefreshGate(workers);
        var release = new CountDownLatch(1);
        var attempts = new AtomicInteger();
        Queue<Thread> failedLookups = new ConcurrentLinkedQueue<>();
        var writes = new AtomicInteger();
        var caller = Thread.currentThread();
        var journal = new StaffActionLogger(Logger.getAnonymousLogger(), workers, () -> null, "fixture", "", directory);
        Runnable lookup = failingLookup(loader, attempts, failedLookups);
        try {
            occupyWorkers(workers, release);
            // The unguarded control submits directly, as before the shutdown gate.
            fillRefreshQueue(guarded ? gate::enqueue : workers, lookup);
            workers.execute(() -> {
                journal.recordStaffAction(UUID.randomUUID(), "Example", null, false, true,
                        "control-write", "accepted-before-close");
                writes.incrementAndGet();
            });
            assertEquals(256, workers.getQueue().size());
            if (guarded) {
                gate.close();
                gate.enqueue(lookup);
            }
            assertEquals(guarded ? 1 : 256, workers.getQueue().size());
            workers.shutdown();
            workers.shutdownNow(); // Runs the actual Staff forced drain with all four workers occupied.
            assertTrue(workers.isTerminated());
            int expectedLookups = guarded ? 0 : 255;
            assertEquals(expectedLookups, attempts.get());
            assertEquals(expectedLookups, failedLookups.size());
            failedLookups.forEach(thread -> assertSame(caller, thread));
            assertEquals(1, writes.get());
            assertAcceptedOutboxRecord();
        } finally {
            release.countDown();
            workers.shutdownNow();
            journal.close();
        }
    }

    private static Runnable failingLookup(ClassLoader loader, AtomicInteger attempts, Queue<Thread> failedLookups) {
        return () -> {
            attempts.incrementAndGet();
            try {
                ServiceLoader.load(Probe.class, loader).findFirst();
            } catch (ServiceConfigurationError missingArchive) {
                failedLookups.add(Thread.currentThread());
            }
        };
    }

    private static void occupyWorkers(Executor workers, CountDownLatch release) throws InterruptedException {
        var started = new CountDownLatch(4);
        for (int i = 0; i < 4; i++) {
            workers.execute(() -> {
                started.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException stopping) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        assertTrue(started.await(2, TimeUnit.SECONDS));
    }

    private static void fillRefreshQueue(Executor queue, Runnable lookup) {
        for (int i = 0; i < 255; i++) {
            queue.execute(lookup);
        }
    }

    private void assertAcceptedOutboxRecord() throws Exception {
        try (var files = Files.list(directory.resolve("discord-outbox"))) {
            Path record = files.filter(path -> path.toString().endsWith(".jsonl")).findFirst().orElseThrow();
            List<String> lines = Files.readAllLines(record);
            assertEquals(1, lines.size());
            assertTrue(lines.getFirst().contains("accepted-before-close"));
        }
    }

    @Test
    void aReadAlreadyInFlightCannotRepublishAfterClosure() throws Exception {
        var workers = ShutdownPoolFixture.create(1, 2);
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
        var workers = ShutdownPoolFixture.create(1, 2);
        var first = new MuteRefreshGate(workers);
        var second = new MuteRefreshGate(workers);
        var publishes = new AtomicInteger();
        try {
            first.close();
            first.close();
            first.enqueue(() -> publishes.set(-1));
            first.read(() -> { throw new AssertionError("post-close read"); }, ignored -> { });
            second.enqueue(() -> second.read(() -> 42, publishes::set));
            workers.shutdown();
            assertTrue(workers.awaitTermination(2, TimeUnit.SECONDS));
            assertEquals(42, publishes.get());
            assertThrows(RejectedExecutionException.class, () -> second.enqueue(() -> publishes.set(-1)));
            second.close();
            assertTrue(workers.getQueue().isEmpty());
            assertEquals(42, publishes.get());
        } finally {
            workers.shutdownNow();
        }
    }
}

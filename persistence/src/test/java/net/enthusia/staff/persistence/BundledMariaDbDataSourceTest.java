package net.enthusia.staff.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class BundledMariaDbDataSourceTest {
    private static final DatabaseConfig DATABASE = new DatabaseConfig(
            "jdbc:mariadb://127.0.0.1:1/test?sslMode=verify-full", "fixture", "synthetic-password", 2, 500);
    private static final String CODEC = "META-INF/services/org.mariadb.jdbc.plugin.Codec";

    @Test
    void absentOrChangedBundleFailsClosedBeforeOpeningAnyConnection() throws Exception {
        assertThrows(IllegalStateException.class, () -> BundledMariaDbDataSource.stage(DATABASE, null));
        byte[] original = connector();
        byte[] changed = original.clone();
        changed[changed.length / 2] ^= 1;
        assertRejected(changed);
        assertRejected(Arrays.copyOf(original, original.length - 1));
        assertRejected(Arrays.copyOf(original, original.length + 1));
    }

    private static void assertRejected(byte[] invalid) {
        var error = assertThrows(IllegalStateException.class,
                () -> BundledMariaDbDataSource.stage(DATABASE, new ByteArrayInputStream(invalid)));
        assertEquals("Bundled MariaDB driver checksum mismatch", error.getMessage());
    }

    @Test
    void faultyResourceCloseStopsStartupBeforeDriverRegistration() throws Exception {
        var stream = new ByteArrayInputStream(connector()) {
            @Override
            public void close() throws IOException {
                throw new IOException("simulated close failure");
            }
        };
        var error = assertThrows(IllegalStateException.class, () -> BundledMariaDbDataSource.stage(DATABASE, stream));
        assertEquals("simulated close failure", error.getCause().getMessage());
        assertFalse(error.getMessage().contains(DATABASE.password()));
    }

    @Test
    @SuppressWarnings("PMD.CloseResource") // The two try-with-resources data sources own their borrowed loaders.
    void independentPoolsKeepTheirOwnConnectorAndCleanUpOnlyTheirOwnCopy() throws Exception {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        byte[] jar = connector();
        Path first;
        Path second;
        try (var a = BundledMariaDbDataSource.stage(DATABASE, new ByteArrayInputStream(jar));
             var b = BundledMariaDbDataSource.stage(DATABASE, new ByteArrayInputStream(jar))) {
            URLClassLoader one = loader(a);
            URLClassLoader two = loader(b);
            assertNotSame(one, two);
            assertSame(ClassLoader.getPlatformClassLoader(), one.getParent());
            assertSame(original, Thread.currentThread().getContextClassLoader());
            first = Path.of(one.getURLs()[0].toURI());
            second = Path.of(two.getURLs()[0].toURI());
            assertTrue(Files.isRegularFile(first));
            assertTrue(Files.isRegularFile(second));
            assertFalse(Files.isSameFile(first, second));
            assertEquals(0L, registrationCount(one));
            assertEquals(0L, registrationCount(two));
            assertNotNull(one.getResource(CODEC));
            closeTwice(a);
            assertThrows(SQLException.class, a::getConnection);
            assertFalse(Files.exists(first.getParent()));
            assertNotNull(two.getResource(CODEC));
            assertTrue(Files.isReadable(second));
        }
        assertFalse(Files.exists(second.getParent()));
    }

    private static void closeTwice(BundledMariaDbDataSource source) {
        source.close();
        source.close();
    }

    @SuppressWarnings("PMD.UseProperClassLoader") // Resolve the fixture dependency from the test's defining loader.
    private static byte[] connector() throws Exception {
        Class<?> driver = Class.forName("org.mariadb.jdbc.Driver", false,
                BundledMariaDbDataSourceTest.class.getClassLoader());
        return Files.readAllBytes(Path.of(driver.getProtectionDomain().getCodeSource().getLocation().toURI()));
    }

    // DriverManager filters by caller; a check from the outer test loader alone would always see zero.
    private static long registrationCount(URLClassLoader connector) throws Exception {
        URL tests = RegistrationProbe.class.getProtectionDomain().getCodeSource().getLocation();
        try (var inspector = new URLClassLoader(new URL[]{tests}, connector)) {
            return (long) inspector.loadClass(RegistrationProbe.class.getName())
                    .getMethod("count", ClassLoader.class).invoke(null, connector);
        }
    }

    public static final class RegistrationProbe {
        @SuppressWarnings({"PMD.UseProperClassLoader", "PMD.CompareObjectsWithEquals"})
        public static long count(ClassLoader connector) {
            // Count classes defined by the exact connector for this pool, not another with the same name.
            return DriverManager.drivers().filter(driver -> driver.getClass().getClassLoader() == connector).count();
        }
    }

    @SuppressWarnings("PMD.AvoidAccessibilityAlteration")
    private static URLClassLoader loader(BundledMariaDbDataSource source) throws ReflectiveOperationException {
        Field field = source.getClass().getDeclaredField("loader");
        field.setAccessible(true);
        return (URLClassLoader) field.get(source);
    }
}

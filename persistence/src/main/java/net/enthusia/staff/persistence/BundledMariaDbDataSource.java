package net.enthusia.staff.persistence;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.HexFormat;
import java.util.Properties;
import java.util.function.Supplier;
import java.util.logging.Logger;
import javax.sql.DataSource;

/**
 * Connector/J discovers codecs and authentication providers when it opens each physical
 * connection. A jar: URL can be reopened long after startup, so the active Paper plugin's
 * path is not a safe place to look up these providers for a running pool.
 */
final class BundledMariaDbDataSource implements DataSource, AutoCloseable {
    static final String RESOURCE = "/META-INF/enthusia/mariadb-java-client.jar.bin";
    // Unmodified org.mariadb.jdbc:mariadb-java-client:3.5.8. Never resolve dependencies at boot.
    private static final int CONNECTOR_BYTES = 767_410;
    private static final String SHA256 = "6127dc7858047b3d4482899139640b0e2ab2b8abdeb708cfb8c011117771cddf";
    private static final System.Logger LOGGER = System.getLogger(BundledMariaDbDataSource.class.getName());
    private final DatabaseConfig database;
    private final Path archive;
    private final URLClassLoader loader;
    private final Driver driver;
    private volatile boolean closed;

    private BundledMariaDbDataSource(DatabaseConfig database, Path archive, URLClassLoader loader, Driver driver) {
        this.database = database;
        this.archive = archive;
        this.loader = loader;
        this.driver = driver;
    }

    static BundledMariaDbDataSource open(DatabaseConfig database) {
        return stage(database, BundledMariaDbDataSource.class.getResourceAsStream(RESOURCE));
    }

    // The returned AutoCloseable owns the loader; both failure paths release it here.
    @SuppressWarnings("PMD.CloseResource")
    static BundledMariaDbDataSource stage(DatabaseConfig database, InputStream source) {
        Path archive = null;
        URLClassLoader loader = null;
        try {
            // Close even a faulty resource before creating or registering a new driver.
            byte[] contents;
            try (source) {
                if (source == null) {
                    throw new IllegalStateException("Bundled MariaDB driver is missing");
                }
                contents = source.readNBytes(CONNECTOR_BYTES + 1);
            }
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(contents);
            if (contents.length != CONNECTOR_BYTES || !SHA256.equals(HexFormat.of().formatHex(hash))) {
                throw new IllegalStateException("Bundled MariaDB driver checksum mismatch");
            }
            // Fresh, private directory; never follow an existing link or use a previous boot's copy.
            archive = Files.createTempDirectory("enthusiastaff-jdbc-").resolve("driver.jar");
            Files.write(archive, contents, StandardOpenOption.CREATE_NEW, LinkOption.NOFOLLOW_LINKS);
            loader = new URLClassLoader("EnthusiaStaff-MariaDB", new URL[]{archive.toUri().toURL()},
                    ClassLoader.getPlatformClassLoader());
            Driver driver = loadDriver(loader);
            // The returned data source owns the loader and archive until close().
            return new BundledMariaDbDataSource(database, archive, loader, driver);
        } catch (IOException | NoSuchAlgorithmException | ReflectiveOperationException failure) {
            release(loader, archive);
            throw new IllegalStateException("Cannot prepare the bundled MariaDB driver", failure);
        } catch (RuntimeException | Error failure) {
            release(loader, archive);
            throw failure;
        }
    }

    @SuppressWarnings({"PMD.UseProperClassLoader", "PMD.CompareObjectsWithEquals"})
    private static Driver loadDriver(URLClassLoader loader) throws ReflectiveOperationException, IOException {
        // DriverManager only permits deregistration by a caller that can see *this* driver.
        // The short-lived factory can see the connector, but the connector cannot see the plugin.
        URL code = MariaDbDriverFactory.class.getProtectionDomain().getCodeSource().getLocation();
        if (!"file".equals(code.getProtocol()) || !code.getHost().isEmpty()) {
            throw new IllegalStateException("Bundled MariaDB factory requires a local code source");
        }
        try (URLClassLoader factory = new URLClassLoader(new URL[]{code}, loader)) {
            Class<?> type = factory.loadClass(MariaDbDriverFactory.class.getName());
            Supplier<?> supplier = (Supplier<?>) type.getConstructor().newInstance();
            Driver driver = createWithoutPluginDiscovery(supplier);
            // Verify the driver's exact defining loader, not the current thread's context or value equality.
            if (driver.getClass().getClassLoader() != loader) {
                throw new IllegalStateException("Unexpected MariaDB driver source");
            }
            return driver;
        }
    }

    @SuppressWarnings({"PMD.UseProperClassLoader", "PMD.CompareObjectsWithEquals"})
    private static Driver createWithoutPluginDiscovery(Supplier<?> supplier) {
        // DriverManager performs its one-time host SPI discovery on the first getDrivers().
        // Never let that scan pin the shaded plugin loader when this is the first pool.
        Thread worker = Thread.currentThread();
        ClassLoader context = worker.getContextClassLoader();
        // Only the defining loader identifies this plugin, independently of the worker's context.
        ClassLoader plugin = BundledMariaDbDataSource.class.getClassLoader();
        if (context != plugin) {
            return Driver.class.cast(supplier.get());
        }
        worker.setContextClassLoader(plugin.getParent());
        try {
            return Driver.class.cast(supplier.get());
        } finally {
            worker.setContextClassLoader(context);
        }
    }

    @Override
    public Connection getConnection() throws SQLException {
        return getConnection(database.username(), database.password());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        if (closed) {
            throw new SQLException("MariaDB data source is closed");
        }
        // Preserve Hikari DriverDataSource's JDBC URL and user/password property precedence.
        Properties properties = new Properties();
        properties.setProperty("user", username == null ? database.username() : username);
        properties.setProperty("password", password == null ? database.password() : password);
        Connection connection = driver.connect(database.jdbcUrl(), properties);
        if (connection == null) {
            throw new SQLException("MariaDB driver rejected the configured JDBC URL");
        }
        return connection;
    }

    @Override
    public void close() {
        synchronized (this) {
            if (!closed) {
                closed = true;
                release(loader, archive);
            }
        }
    }

    private static void release(URLClassLoader loader, Path archive) {
        try {
            if (loader != null) {
                loader.close();
            }
        } catch (IOException failure) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not close the isolated MariaDB driver", failure);
        }
        if (archive != null) {
            try {
                Files.deleteIfExists(archive);
                Files.deleteIfExists(archive.getParent());
            } catch (IOException failure) {
                LOGGER.log(System.Logger.Level.WARNING, "Could not remove the private MariaDB driver copy", failure);
            }
        }
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }

    @Override
    public void setLogWriter(PrintWriter writer) throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }

    @Override
    public int getLoginTimeout() {
        return DriverManager.getLoginTimeout();
    }

    @Override
    public void setLoginTimeout(int seconds) {
        DriverManager.setLoginTimeout(seconds);
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return driver.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> type) throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }

    @Override
    public boolean isWrapperFor(Class<?> type) {
        return false;
    }
}

package net.enthusia.staff.persistence;

import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Enumeration;
import java.util.function.Supplier;

/** Loaded in a child of the isolated connector loader. No references to plugin-owned types. */
public final class MariaDbDriverFactory implements Supplier<Driver> {
    @Override
    @SuppressWarnings({"PMD.UseProperClassLoader", "PMD.CompareObjectsWithEquals"})
    public Driver get() {
        try {
            // This factory must be defined by a child of our exact connector loader, not the worker context.
            ClassLoader connector = MariaDbDriverFactory.class.getClassLoader().getParent();
            if (connector == null || !"EnthusiaStaff-MariaDB".equals(connector.getName())
                    || connector.getParent() != ClassLoader.getPlatformClassLoader()) {
                throw new IllegalStateException("Private MariaDB driver class loader is required");
            }
            Driver driver = Class.forName("org.mariadb.jdbc.Driver", true, connector)
                    .asSubclass(Driver.class).getConstructor().newInstance();
            // Connector/J auto-registers a separate instance. Hikari uses our explicit driver,
            // so do not pin the loader in DriverManager or touch other plugins' registrations.
            Enumeration<Driver> drivers = DriverManager.getDrivers();
            while (drivers.hasMoreElements()) {
                Driver registered = drivers.nextElement();
                // A like-named driver defined by any other loader belongs to that loader.
                if (registered.getClass() == driver.getClass()) {
                    DriverManager.deregisterDriver(registered);
                }
            }
            return driver;
        } catch (ReflectiveOperationException | SQLException failure) {
            throw new IllegalStateException("Cannot initialize the private MariaDB driver", failure);
        }
    }
}

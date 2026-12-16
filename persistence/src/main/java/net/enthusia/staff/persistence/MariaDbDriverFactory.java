package net.enthusia.staff.persistence;

import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Enumeration;
import java.util.function.Supplier;

/** Loaded in a child of the isolated connector loader. No references to plugin-owned types. */
public final class MariaDbDriverFactory implements Supplier<Driver> {
    @Override
    public Driver get() {
        try {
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

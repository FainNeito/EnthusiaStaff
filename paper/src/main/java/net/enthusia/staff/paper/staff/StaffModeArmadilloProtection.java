package net.enthusia.staff.paper.staff;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.logging.Level;
import org.bukkit.World;
import org.bukkit.entity.Armadillo;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/** Keeps active staff out of the armadillo's proximity-based danger check. */
public final class StaffModeArmadilloProtection implements Listener, AutoCloseable {
    private final JavaPlugin plugin;
    private final StaffModeManager staffMode;
    private final SensorAccess sensor;
    private final Map<UUID, InstalledSensor> installed = new ConcurrentHashMap<>();
    private boolean installationFailed;

    private StaffModeArmadilloProtection(JavaPlugin plugin, StaffModeManager staffMode, SensorAccess sensor) {
        this.plugin = plugin;
        this.staffMode = staffMode;
        this.sensor = sensor;
    }

    public static StaffModeArmadilloProtection install(JavaPlugin plugin, StaffModeManager staffMode) {
        final SensorAccess sensor;
        try {
            sensor = SensorAccess.resolve();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            plugin.getLogger().log(Level.WARNING, "Armadillo Staff Mode protection unavailable on this server", failure);
            return null;
        }
        StaffModeArmadilloProtection protection = new StaffModeArmadilloProtection(plugin, staffMode, sensor);
        plugin.getServer().getPluginManager().registerEvents(protection, plugin);
        for (World world : plugin.getServer().getWorlds()) {
            for (Armadillo armadillo : world.getEntitiesByClass(Armadillo.class)) {
                protection.protect(armadillo);
            }
        }
        return protection;
    }

    @EventHandler
    public void onEntityAdded(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof Armadillo armadillo) {
            protect(armadillo);
        }
    }

    @EventHandler
    public void onEntityRemoved(EntityRemoveFromWorldEvent event) {
        if (event.getEntity() instanceof Armadillo armadillo) {
            InstalledSensor previous = installed.remove(armadillo.getUniqueId());
            if (previous != null) {
                previous.restore(sensor.scareType());
            }
        }
    }

    @Override
    public void close() {
        installed.values().forEach(previous -> previous.restore(sensor.scareType()));
        installed.clear();
    }

    private void protect(Armadillo armadillo) {
        UUID id = armadillo.getUniqueId();
        if (installationFailed || installed.containsKey(id)) {
            return;
        }
        try {
            installed.put(id, sensor.replace(armadillo, staffMode::active));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            installationFailed = true;
            close();
            plugin.getLogger().log(Level.WARNING, "Could not install the armadillo danger sensor filter", failure);
        }
    }

    private record InstalledSensor(Map<Object, Object> sensors, Object original, Object filtered) {
        void restore(Object scareType) {
            sensors.replace(scareType, filtered, original);
        }
    }

    // Paper has no event for this brain sensor. Replace just the proximity sensor on each
    // armadillo and delegate everything except active staff detection to the server's predicate.
    private record SensorAccess(
            Object scareType,
            Class<?> serverPlayer,
            Method getHandle,
            Method getBrain,
            Method getUuid,
            VarHandle sensors,
            VarHandle scanRate,
            VarHandle mobTest,
            VarHandle readyTest,
            VarHandle memory,
            VarHandle memoryTimeToLive,
            Constructor<?> constructor
    ) {
        static SensorAccess resolve() throws ReflectiveOperationException {
            Class<?> sensorType = Class.forName("net.minecraft.world.entity.ai.sensing.SensorType");
            Class<?> sensor = Class.forName("net.minecraft.world.entity.ai.sensing.Sensor");
            Class<?> mobSensor = Class.forName("net.minecraft.world.entity.ai.sensing.MobSensor");
            Class<?> armadillo = Class.forName("net.minecraft.world.entity.animal.armadillo.Armadillo");
            Class<?> craftArmadillo = Class.forName("org.bukkit.craftbukkit.entity.CraftArmadillo");
            Class<?> brain = Class.forName("net.minecraft.world.entity.ai.Brain");
            Class<?> serverPlayer = Class.forName("net.minecraft.server.level.ServerPlayer");
            Class<?> memoryType = mobSensor.getDeclaredField("toSet").getType();
            MethodHandles.Lookup mobSensorLookup = MethodHandles.privateLookupIn(mobSensor, MethodHandles.lookup());
            return new SensorAccess(
                    sensorType.getField("ARMADILLO_SCARE_DETECTED").get(null),
                    serverPlayer,
                    craftArmadillo.getMethod("getHandle"),
                    armadillo.getMethod("getBrain"),
                    serverPlayer.getMethod("getUUID"),
                    MethodHandles.privateLookupIn(brain, MethodHandles.lookup())
                            .findVarHandle(brain, "sensors", Map.class),
                    MethodHandles.privateLookupIn(sensor, MethodHandles.lookup())
                            .findVarHandle(sensor, "scanRate", int.class),
                    mobSensorLookup.findVarHandle(mobSensor, "mobTest", BiPredicate.class),
                    mobSensorLookup.findVarHandle(mobSensor, "readyTest", Predicate.class),
                    mobSensorLookup.findVarHandle(mobSensor, "toSet", memoryType),
                    mobSensorLookup.findVarHandle(mobSensor, "memoryTimeToLive", int.class),
                    mobSensor.getConstructor(int.class, BiPredicate.class, Predicate.class, memoryType, int.class)
            );
        }

        @SuppressWarnings("unchecked")
        InstalledSensor replace(Armadillo armadillo, Predicate<UUID> onDuty) throws ReflectiveOperationException {
            Object brain = getBrain.invoke(getHandle.invoke(armadillo));
            Map<Object, Object> allSensors = (Map<Object, Object>) sensors.get(brain);
            Object original = allSensors.get(scareType);
            BiPredicate<Object, Object> vanilla = (BiPredicate<Object, Object>) mobTest.get(original);
            BiPredicate<Object, Object> ignoreStaff = (mob, candidate) ->
                    vanilla.test(mob, candidate) && !isOnDuty(candidate, onDuty);
            Object filtered = constructor.newInstance(
                    (int) scanRate.get(original), ignoreStaff, readyTest.get(original),
                    memory.get(original), (int) memoryTimeToLive.get(original));
            allSensors.put(scareType, filtered);
            return new InstalledSensor(allSensors, original, filtered);
        }

        private boolean isOnDuty(Object candidate, Predicate<UUID> onDuty) {
            if (!serverPlayer.isInstance(candidate)) {
                return false;
            }
            try {
                return onDuty.test((UUID) getUuid.invoke(candidate));
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Could not read the player UUID for armadillo protection", failure);
            }
        }

    }
}

package proof.gui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * PAPER-ONLY disposable protocol smoke. It cannot issue or approve a sanction.
 * Never load on production. No punishment policy/config/data files are changed.
 */
public final class PunishmentGuiSmoke extends JavaPlugin implements Listener {
    private static final Path PROOF = Path.of("punishment-gui-smoke.txt");
    private static final int EXPECTED_TOP_SLOTS = 54;
    private static final String EXPECTED_HOLDER = "PunishmentTargetPickerHolder";
    private static final int REFRESH_SLOT = 49;
    private static final int CLOSE_SLOT = 51;
    private static final int REFRESHED_PICKER_OPEN_COUNT = 2;
    private static final int TARGET_PICKER_OPEN_COUNT = 3;
    private static final int TARGET_HEAD_SLOT = 9;
    private static final String TEST_TARGET = "GuiTarget";
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean staffAttempted = new AtomicBoolean();
    private final AtomicInteger pickerOpens = new AtomicInteger();
    private final AtomicBoolean closeControlClicked = new AtomicBoolean();
    private final AtomicBoolean closeConfirmed = new AtomicBoolean();
    private final AtomicBoolean targetHeadClicked = new AtomicBoolean();
    private UUID targetId;

    @Override
    public void onEnable() {
        if (!disposableServerConfigured()) {
            getLogger().severe("Refusing to enable: disposable loopback offline server required");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Plugin staff = getServer().getPluginManager().getPlugin("EnthusiaStaff");
        Plugin luckPerms = getServer().getPluginManager().getPlugin("LuckPerms");
        if (luckPerms == null || !luckPerms.isEnabled()) {
            getLogger().severe("Real LuckPerms is required for hierarchy proof");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        if (staff == null || !staff.isEnabled()) {
            getLogger().severe("EnthusiaStaff unavailable");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            Files.deleteIfExists(PROOF);
            marker("HARNESS_READY=true");
        } catch (IOException exception) {
            getLogger().severe("Failed to initialize evidence: " + exception);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(this, this);
    }

    private boolean disposableServerConfigured() {
        return Boolean.getBoolean("enthusia.gui.smoke.isolated")
                && "127.0.0.1".equals(getServer().getIp())
                && !getServer().getOnlineMode()
                && getServer().getMaxPlayers() <= 2
                && "jdbc:mariadb://127.0.0.1:3307/enthusiastaff_gui_smoke"
                        .equals(System.getenv("ES_DATABASE_URL"));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        if (!started.compareAndSet(false, true)) {
            return;
        }
        Player player = event.getPlayer();
        targetId = player.getUniqueId();
        // Permissions affect only this disposable proof owner, never production.
        player.addAttachment(this, "enthusiastaff.identity.owner", true);
        player.addAttachment(this, "enthusiastaff.rank.founder", true);
        player.addAttachment(this, "enthusiastaff.punish", true);
        player.addAttachment(this, "enthusiastaff.staffmode", true);
        marker("CLIENT_JOIN=true");
        // Real local LuckPerms identity is required for actual rank hierarchy.
        Bukkit.getScheduler().runTaskLater(this, () -> provisionOwnerLuckPerms(player), 12L);
        Bukkit.getScheduler().runTaskLater(this, () -> attemptOffDutyPunish(player), 35L);
        Bukkit.getScheduler().runTaskLater(this, () -> confirmOffDutyBlocked(player), 75L);
        Bukkit.getScheduler().runTaskLater(this, () -> enterStaffMode(player), 100L);
        Bukkit.getScheduler().runTaskLater(this, () -> attemptOnDutyPunish(player), 200L);
        Bukkit.getScheduler().runTaskLater(this, () -> verifyPickerClosedBeforeReopen(player), 310L);
        Bukkit.getScheduler().runTaskLater(this, () -> reopenForDisposableTarget(player), 370L);
        // Category validity is checked synchronously in onInventoryOpen,
        // rather than in a task that could outlive the protocol client.
    }

    private void provisionOwnerLuckPerms(Player player) {
        if (!player.isOnline()) {
            marker("FAIL=owner_left_before_luckperms_identity");
            return;
        }
        boolean accepted = getServer().dispatchCommand(
                getServer().getConsoleSender(),
                "lp user " + player.getUniqueId()
                        + " permission set enthusiastaff.identity.owner true"
        );
        marker("LUCKPERMS_OWNER_IDENTITY_HANDLED=" + accepted);
    }

    private void attemptOffDutyPunish(Player player) {
        if (!player.isOnline()) {
            marker("FAIL=proof_player_left_before_denial");
            return;
        }
        marker("OFF_DUTY_PUNISH_HANDLED=" + player.performCommand("punish"));
    }

    private void confirmOffDutyBlocked(Player player) {
        if (!player.isOnline() || expected(player.getOpenInventory().getTopInventory())) {
            marker("FAIL=off_duty_picker_open_or_player_left");
            return;
        }
        marker("OFF_DUTY_PICKER_BLOCKED=true");
    }

    private void enterStaffMode(Player player) {
        if (player.isOnline()) {
            staffAttempted.set(true);
            marker("STAFF_COMMAND_ACCEPTED=" + player.performCommand("staff"));
        }
    }

    private void attemptOnDutyPunish(Player player) {
        if (!player.isOnline()) {
            marker("FAIL=proof_player_left");
            return;
        }
        marker("PUNISH_COMMAND_ACCEPTED=" + player.performCommand("punish"));
    }

    private void verifyPickerClosedBeforeReopen(Player player) {
        if (!player.isOnline()) {
            marker("FAIL=proof_player_disconnected");
            return;
        }
        Inventory top = player.getOpenInventory().getTopInventory();
        if (expected(top) || !closeConfirmed.get()
                || pickerOpens.get() != REFRESHED_PICKER_OPEN_COUNT) {
            marker("FAIL=picker_close_not_confirmed_before_reopen");
            return;
        }
        marker("PICKER_CLOSED_AT_CHECKPOINT=true");
    }

    private void reopenForDisposableTarget(Player player) {
        Player disposableTarget = getServer().getPlayerExact(TEST_TARGET);
        if (!player.isOnline() || disposableTarget == null || !disposableTarget.isOnline()
                || getServer().getOnlinePlayers().size() != 2 || !closeConfirmed.get()) {
            marker("FAIL=dedicated_target_not_connected");
            return;
        }
        marker("DEDICATED_TARGET_ONLINE=true");
        marker("DISPOSABLE_TARGET_UUID=" + disposableTarget.getUniqueId());
        marker("TARGET_PICKER_REOPEN_HANDLED=" + player.performCommand("punish"));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player) || !player.getUniqueId().equals(targetId)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        String title = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        marker("INVENTORY_OPEN|title=" + title.replace('\n', ' ') + "|size=" + top.getSize()
                + "|holder=" + holderName(top));
        if ("PunishmentGuiHolder".equals(holderName(top))) {
            if (!targetHeadClicked.get() || !expectedCategoryTitle(title)
                    || top.getSize() != EXPECTED_TOP_SLOTS) {
                marker("FAIL=unapproved_category_navigation");
            } else {
                marker("TARGET_CATEGORIES_OPEN=true");
            }
        }
        if (expected(top)) {
            if (!staffAttempted.get()) {
                marker("FAIL=off_duty_picker_open");
                return;
            }
            marker("PICKER_OPEN=true");
            if (pickerOpens.incrementAndGet() == REFRESHED_PICKER_OPEN_COUNT) {
                marker("PICKER_REFRESH_OPEN=true");
            }
        }
    }

    /** Observe only Refresh, Close and one known disposable target-head click. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickerControl(InventoryClickEvent event) {
        if (!isProofPickerControl(event)) {
            return;
        }
        int slot = event.getRawSlot();
        if (slot == REFRESH_SLOT) {
            recordRefreshControl(event);
        } else if (slot == CLOSE_SLOT) {
            recordCloseControl(event);
        } else if (slot == TARGET_HEAD_SLOT) {
            recordDisposableTargetClick(event);
        } else {
            marker("FAIL=unapproved_picker_slot_clicked");
        }
    }

    private boolean isProofPickerControl(InventoryClickEvent event) {
        return event.getWhoClicked() instanceof Player player
                && player.getUniqueId().equals(targetId)
                && expected(event.getView().getTopInventory());
    }

    private static boolean matchesControl(InventoryClickEvent event, Material expectedMaterial) {
        return event.getCurrentItem() != null
                && event.getCurrentItem().getType() == expectedMaterial;
    }

    private void recordRefreshControl(InventoryClickEvent event) {
        if (!matchesControl(event, Material.CLOCK)) {
            marker("FAIL=refresh_control_material_changed");
            return;
        }
        marker("REFRESH_CLICK_OBSERVED=true");
    }

    private void recordCloseControl(InventoryClickEvent event) {
        if (!matchesControl(event, Material.BARRIER)) {
            marker("FAIL=close_control_material_changed");
            return;
        }
        closeControlClicked.set(true);
        marker("CLOSE_CLICK_OBSERVED=true");
    }

    private void recordDisposableTargetClick(InventoryClickEvent event) {
        Player target = getServer().getPlayerExact(TEST_TARGET);
        if (!closeConfirmed.get() || pickerOpens.get() != TARGET_PICKER_OPEN_COUNT
                || getServer().getOnlinePlayers().size() != 2
                || target == null || !target.isOnline()
                || !matchesControl(event, Material.PLAYER_HEAD)) {
            marker("FAIL=disposable_target_head_not_verified");
            return;
        }
        targetHeadClicked.set(true);
        marker("TARGET_HEAD_CLICK_OBSERVED=true");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPickerClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player
                && player.getUniqueId().equals(targetId)
                && expected(event.getView().getTopInventory())
                && closeControlClicked.compareAndSet(true, false)) {
            closeConfirmed.set(true);
            marker("PICKER_CLOSED_AFTER_CONTROL=true");
        }
    }

    private boolean expectedCategoryTitle(String title) {
        Player target = getServer().getPlayerExact(TEST_TARGET);
        return target != null && ("Punish · " + TEST_TARGET).equals(title);
    }

    private static boolean expected(Inventory inventory) {
        return inventory.getSize() == EXPECTED_TOP_SLOTS
                && EXPECTED_HOLDER.equals(holderName(inventory));
    }

    private static String holderName(Inventory inventory) {
        InventoryHolder holder = inventory.getHolder(false);
        return holder == null ? "none" : holder.getClass().getSimpleName();
    }

    private void marker(String line) {
        getLogger().info("GUI_SMOKE|" + line);
        try {
            Files.writeString(PROOF, line + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException exception) {
            getLogger().severe("Cannot write GUI smoke evidence: " + exception);
        }
    }
}

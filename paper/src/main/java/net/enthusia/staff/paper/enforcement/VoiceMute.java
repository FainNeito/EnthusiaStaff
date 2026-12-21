package net.enthusia.staff.paper.enforcement;

import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import java.util.UUID;
import java.util.function.Function;
import net.enthusia.staff.paper.enforcement.MuteEnforcementListener.CachedMuteStatus;
import org.bukkit.plugin.Plugin;

/** Optional API boundary. The audio thread must never query storage or Bukkit. */
final class VoiceMute implements VoicechatPlugin, AutoCloseable {
    private static final Function<UUID, CachedMuteStatus> DISABLED = ignored -> CachedMuteStatus.CLEAR;
    private volatile Function<UUID, CachedMuteStatus> lookup;

    VoiceMute(Function<UUID, CachedMuteStatus> lookup) {
        this.lookup = lookup;
    }

    static AutoCloseable install(Plugin plugin, Function<UUID, CachedMuteStatus> lookup) {
        var service = plugin.getServer().getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) {
            throw new IllegalStateException("Missing BukkitVoicechatService");
        }
        VoiceMute hook = new VoiceMute(lookup);
        service.registerPlugin(hook);
        plugin.getLogger().info("Simple Voice Chat microphone mute enforcement registered");
        return hook;
    }

    @Override
    public String getPluginId() {
        return "enthusiastaff";
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MicrophonePacketEvent.class, this::microphone, Integer.MAX_VALUE);
    }

    void microphone(MicrophonePacketEvent event) {
        var active = lookup;
        if (active == DISABLED) {
            return;
        }
        var sender = event.getSenderConnection();
        if (sender == null || active.apply(sender.getPlayer().getUuid()) != CachedMuteStatus.CLEAR) {
            event.cancel();
        }
    }

    @Override
    public void close() {
        // Voicechat has no unregister method. Release the listener and ignore future callbacks.
        lookup = DISABLED;
    }
}

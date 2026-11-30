package dev.relique.whitelister;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Thread-safe wrapper around config.yml. */
public final class Settings {
    public record RoleInfo(long id, String name, int limit, boolean admin) {}

    public static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.builder().character('&').hexColors().build();

    private final ReliqueWhitelister plugin;

    public Settings(ReliqueWhitelister plugin) {
        this.plugin = plugin;
    }

    private static long parse(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return 0L;
        }
    }

    public synchronized String token() { return plugin.getConfig().getString("bot-token", "").trim(); }
    public synchronized long guildId() { return parse(plugin.getConfig().getString("guild-id", "")); }
    public synchronized long channelId() { return parse(plugin.getConfig().getString("channel-id", "")); }
    public synchronized boolean enabled() { return plugin.getConfig().getBoolean("enabled", true); }
    public synchronized boolean bypassOps() { return plugin.getConfig().getBoolean("bypass-ops", true); }
    public synchronized boolean kickOnRemove() { return plugin.getConfig().getBoolean("kick-on-remove", true); }
    public synchronized int defaultLimit() { return plugin.getConfig().getInt("default-limit", 3); }

    public synchronized String successEmoji() { return plugin.getConfig().getString("emojis.success", "✅"); }
    public synchronized String failureEmoji() { return plugin.getConfig().getString("emojis.failure", "⛔"); }

    public synchronized void setEmoji(boolean success, String formatted) {
        plugin.getConfig().set(success ? "emojis.success" : "emojis.failure", formatted);
        plugin.saveConfig();
    }

    public synchronized String msg(String key, String... kv) {
        String text = plugin.getConfig().getString("messages." + key, key);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            text = text.replace("{" + kv[i] + "}", kv[i + 1]);
        }
        return text;
    }

    public synchronized Component kickScreen(String player) {
        List<String> lines = plugin.getConfig().getStringList("kick-screen");
        String invite = plugin.getConfig().getString("invite-link", "");
        Component out = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).replace("{player}", player).replace("{invite}", invite);
            out = out.append(LEGACY.deserialize(line));
            if (i < lines.size() - 1) out = out.append(Component.newline());
        }
        return out;
    }

    // ---- roles ----

    public synchronized List<RoleInfo> roles() {
        List<RoleInfo> out = new ArrayList<>();
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("roles");
        if (sec == null) return out;
        for (String key : sec.getKeys(false)) {
            ConfigurationSection r = sec.getConfigurationSection(key);
            if (r == null) continue;
            out.add(new RoleInfo(parse(key), r.getString("name", key), r.getInt("limit", 1), r.getBoolean("admin", false)));
        }
        return out;
    }

    public synchronized void addRole(long id, String name, int limit, boolean admin) {
        String base = "roles." + id;
        plugin.getConfig().set(base + ".name", name);
        plugin.getConfig().set(base + ".limit", limit);
        plugin.getConfig().set(base + ".admin", admin);
        plugin.saveConfig();
    }

    public synchronized boolean removeRole(long id) {
        if (!plugin.getConfig().contains("roles." + id)) return false;
        plugin.getConfig().set("roles." + id, null);
        plugin.saveConfig();
        return true;
    }

    public synchronized boolean isAdminRole(Collection<Long> roleIds) {
        for (RoleInfo r : roles()) {
            if (r.admin() && roleIds.contains(r.id())) return true;
        }
        return false;
    }

    /** Highest limit among the member's configured roles, or the default limit. */
    public synchronized int limitFor(Collection<Long> roleIds) {
        int best = -1;
        for (RoleInfo r : roles()) {
            if (!roleIds.contains(r.id())) continue;
            if (r.admin()) return Integer.MAX_VALUE;
            best = Math.max(best, r.limit());
        }
        return best >= 0 ? best : defaultLimit();
    }
}

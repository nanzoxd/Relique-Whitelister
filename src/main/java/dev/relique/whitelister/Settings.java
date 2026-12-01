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
    public synchronized boolean ephemeral() { return plugin.getConfig().getBoolean("replies.ephemeral", true); }
    public synchronized int deleteAfter() { return Math.max(0, plugin.getConfig().getInt("replies.channel-delete-after", 10)); }
    /** replies.accent-color: "" = no coloured side line (same as Relique bot), or a hex like "#2ecc71". */
    public synchronized java.awt.Color accentColor() {
        String c = plugin.getConfig().getString("replies.accent-color", "").trim();
        if (c.isEmpty()) return null;
        try { return java.awt.Color.decode(c.startsWith("#") ? c : "#" + c); } catch (Exception ex) { return null; }
    }
    /** whitelisted-role-id: Discord role given after a successful whitelist ("" / 0 = off). */
    public synchronized long whitelistedRoleId() {
        try { return Long.parseLong(plugin.getConfig().getString("whitelisted-role-id", "").trim()); } catch (Exception ex) { return 0L; }
    }
    /** admin-limit: how many accounts admins (Manage Server / admin roles) can whitelist. -1 = unlimited. */
    public synchronized int adminLimit() {
        int v = plugin.getConfig().getInt("admin-limit", -1);
        return v < 0 ? Integer.MAX_VALUE : v;
    }
    /** Limit for a member: unlimited-user-ids are always unlimited, admins use admin-limit, others their role/default limit. */
    public int limitFor(long userId, boolean admin, Collection<Long> roleIds) {
        if (isUnlimitedUser(userId)) return Integer.MAX_VALUE;
        return admin ? adminLimit() : limitFor(roleIds);
    }
    public synchronized boolean dmEnabled() { return plugin.getConfig().getBoolean("replies.dm", true); }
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
        return text.replace("{success}", successEmoji()).replace("{failure}", failureEmoji());
    }

    /** In-game chat can't show Discord emojis: strip them (and leftover double spaces). */
    public synchronized String plain(String text) {
        return text.replace(successEmoji(), "").replace(failureEmoji(), "")
                .replaceAll("<a?:\\w+:\\d+>", "").replaceAll("\\s{2,}", " ").trim();
    }

    public synchronized Component kickScreen(String player) {
        List<String> lines = plugin.getConfig().getStringList("kick-screen");
        Component out = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).replace("{player}", player);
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

    /** Discord user IDs listed under unlimited-user-ids in config.yml: no limit, can remove anyone's players. */
    public synchronized boolean isUnlimitedUser(long userId) {
        for (String s : plugin.getConfig().getStringList("unlimited-user-ids")) {
            if (s.trim().equals(String.valueOf(userId))) return true;
        }
        return false;
    }

    public synchronized boolean isAdminRole(Collection<Long> roleIds) {
        for (RoleInfo r : roles()) {
            if (r.admin() && roleIds.contains(r.id())) return true;
        }
        return false;
    }

    /** Limit for names typed in the whitelist channel: always the configured role/default limit, admins included. */
    public synchronized int typedLimitFor(Collection<Long> roleIds) {
        int best = -1;
        for (RoleInfo r : roles()) {
            if (roleIds.contains(r.id())) best = Math.max(best, r.limit());
        }
        if (best < 0) best = defaultLimit();
        return best < 0 ? Integer.MAX_VALUE : best;
    }

    /** Highest limit among the member's configured roles, or the default limit. */
    public synchronized int limitFor(Collection<Long> roleIds) {
        int best = -1;
        for (RoleInfo r : roles()) {
            if (!roleIds.contains(r.id())) continue;
            if (r.admin()) return Integer.MAX_VALUE;
            best = Math.max(best, r.limit());
        }
        int def = defaultLimit();
        if (best < 0) best = def;
        return best < 0 ? Integer.MAX_VALUE : best; // -1 = unlimited
    }
}

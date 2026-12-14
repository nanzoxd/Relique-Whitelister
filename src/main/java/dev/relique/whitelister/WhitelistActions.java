package dev.relique.whitelister;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.regex.Pattern;

/** Shared add/remove logic used by both Discord and in-game commands. */
public final class WhitelistActions {
    public record Result(boolean ok, String text) {}

    // Java names (3-16) with optional leading "." for Floodgate/Bedrock
    private static final Pattern NAME = Pattern.compile("^\\.?[A-Za-z0-9_]{3,16}$");

    private final ReliqueWhitelister plugin;
    private final Settings settings;
    private final WhitelistStore store;

    public WhitelistActions(ReliqueWhitelister plugin, Settings settings, WhitelistStore store) {
        this.plugin = plugin;
        this.settings = settings;
        this.store = store;
    }

    public static boolean validName(String name) {
        return NAME.matcher(name).matches();
    }

    /** Fills every template placeholder: {player} {user} {count} {max} (+ {success}/{failure} in Settings.msg). */
    private String text(String key, String player, long owner, int limit) {
        return settings.msg(key,
                "player", player,
                "user", owner == 0L ? "" : "<@" + owner + ">",
                "count", String.valueOf(store.countOwned(owner)),
                "max", limit == Integer.MAX_VALUE ? "\u221e" : String.valueOf(limit));
    }

    /** Text of the private message sent to the member after a successful whitelist. */
    public String dmText(String name, long owner, int limit) {
        return text("dm-added", name, owner, limit);
    }

    public Result add(String name, long owner, int limit) {
        if (!validName(name)) return new Result(false, text("invalid-name", name, owner, limit));
        if (store.isWhitelisted(name)) return new Result(false, text("already-whitelisted", name, owner, limit));
        if (limit != Integer.MAX_VALUE && store.countOwned(owner) >= limit) {
            return new Result(false, text("limit-reached", name, owner, limit));
        }
        store.add(name, owner);
        return new Result(true, text("whitelist-added", name, owner, limit));
    }

    public Result remove(String name, long requester, boolean admin) {
        WhitelistStore.Entry e = store.get(name);
        if (e == null) return new Result(false, text("player-not-found", name, requester, 0));
        if (!admin && e.owner() != requester) return new Result(false, text("not-yours", name, requester, 0));
        store.remove(name);
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player p = Bukkit.getPlayerExact(e.name());
            if (p != null && !p.isOp()) p.kick(settings.kickScreen(p.getName()));
        });
        return new Result(true, text("whitelist-removed", e.name(), requester, 0));
    }

    /** Removes every player a Discord user whitelisted and kicks them if online. */
    public java.util.List<WhitelistStore.Entry> removeAllOwnedBy(long owner) {
        java.util.List<WhitelistStore.Entry> removed = store.removeAllOwnedBy(owner);
        if (removed.isEmpty()) return removed;
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (WhitelistStore.Entry e : removed) {
                Player p = Bukkit.getPlayerExact(e.name());
                if (p != null && !p.isOp()) p.kick(settings.kickScreen(p.getName()));
            }
        });
        return removed;
    }
}

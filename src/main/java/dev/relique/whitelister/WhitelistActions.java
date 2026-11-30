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

    public Result add(String name, long owner, int limit) {
        if (!validName(name)) return new Result(false, settings.msg("invalid-name", "player", name));
        if (store.isWhitelisted(name)) return new Result(false, settings.msg("already-whitelisted", "player", name));
        if (limit != Integer.MAX_VALUE && store.countOwned(owner) >= limit) {
            return new Result(false, settings.msg("limit-reached", "max", String.valueOf(limit)));
        }
        store.add(name, owner);
        return new Result(true, settings.msg("whitelist-added", "player", name));
    }

    public Result remove(String name, long requester, boolean admin) {
        WhitelistStore.Entry e = store.get(name);
        if (e == null) return new Result(false, settings.msg("player-not-found", "player", name));
        if (!admin && e.owner() != requester) return new Result(false, settings.msg("not-yours"));
        store.remove(name);
        if (settings.kickOnRemove()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                Player p = Bukkit.getPlayerExact(e.name());
                if (p != null && !(settings.bypassOps() && p.isOp())) p.kick(settings.kickScreen(p.getName()));
            });
        }
        return new Result(true, settings.msg("whitelist-removed", "player", e.name()));
    }
}

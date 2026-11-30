package dev.relique.whitelister;

import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

/** Shows the custom whitelist screen. */
public final class LoginListener implements Listener {
    private final Settings settings;
    private final WhitelistStore store;

    public LoginListener(Settings settings, WhitelistStore store) {
        this.settings = settings;
        this.store = store;
    }

    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (!settings.enabled()) return;
        if (store.isWhitelisted(e.getName())) return;
        if (settings.bypassOps() && Bukkit.getOfflinePlayer(e.getUniqueId()).isOp()) return;
        e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_WHITELIST, settings.kickScreen(e.getName()));
    }
}

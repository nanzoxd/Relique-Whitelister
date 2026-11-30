package dev.relique.whitelister;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

public final class ReliqueWhitelister extends JavaPlugin {
    private final Object discordLock = new Object();
    private Settings settings;
    private WhitelistStore store;
    private DiscordService discord;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = new Settings(this);
        store = new WhitelistStore(new File(getDataFolder(), "whitelist.yml"), getLogger());
        store.load();

        // We handle the whitelist ourselves (custom screen) - vanilla whitelist would show its own message first.
        if (Bukkit.hasWhitelist()) {
            Bukkit.setWhitelist(false);
            getLogger().info("Vanilla whitelist disabled - ReliqueWhitelister handles it now.");
        }

        WhitelistActions actions = new WhitelistActions(this, settings, store);
        discord = new DiscordService(settings, store, actions, getLogger());

        Bukkit.getPluginManager().registerEvents(new LoginListener(settings, store), this);

        PluginCommand cmd = getCommand("reliquewhitelist");
        if (cmd != null) {
            WhitelistCommand handler = new WhitelistCommand(this, settings, store, actions, discord);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        restartDiscord();
    }

    @Override
    public void onDisable() {
        if (discord != null) {
            synchronized (discordLock) {
                discord.stop();
            }
        }
    }

    public void reloadAll() {
        reloadConfig();
        store.load();
        restartDiscord();
    }

    private void restartDiscord() {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            synchronized (discordLock) {
                discord.stop();
                discord.start();
            }
        });
    }
}

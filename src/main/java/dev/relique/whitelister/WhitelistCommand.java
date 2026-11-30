package dev.relique.whitelister;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** /reliquewhitelist (aliases: /rwl, /rwhitelist) */
public final class WhitelistCommand implements CommandExecutor, TabCompleter {
    private final ReliqueWhitelister plugin;
    private final Settings settings;
    private final WhitelistStore store;
    private final WhitelistActions actions;
    private final DiscordService discord;

    public WhitelistCommand(ReliqueWhitelister plugin, Settings settings, WhitelistStore store,
                            WhitelistActions actions, DiscordService discord) {
        this.plugin = plugin;
        this.settings = settings;
        this.store = store;
        this.actions = actions;
        this.discord = discord;
    }

    private void send(CommandSender to, String text) {
        to.sendMessage(Settings.LEGACY.deserialize("&8[&6Relique&8] &7" + settings.plain(text)));
    }

    private void help(CommandSender to) {
        send(to, "/rwl add <player> | remove <player> | list | reload");
        send(to, "/rwl successemoji <emoji> | failureemoji <emoji>");
        send(to, "/rwl role add <roleId> [limit] [admin] | role remove <roleId> | role list");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] a) {
        if (a.length == 0) {
            help(sender);
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (a.length < 2) { help(sender); return true; }
                send(sender, actions.add(a[1], 0L, Integer.MAX_VALUE).text());
            }
            case "remove" -> {
                if (a.length < 2) { help(sender); return true; }
                send(sender, actions.remove(a[1], 0L, true).text());
            }
            case "list" -> {
                List<WhitelistStore.Entry> all = store.all();
                if (all.isEmpty()) { send(sender, settings.msg("list-empty")); return true; }
                send(sender, "Whitelisted (" + all.size() + "): &f"
                        + all.stream().map(WhitelistStore.Entry::name).collect(Collectors.joining("&7, &f")));
            }
            case "reload" -> {
                plugin.reloadAll();
                send(sender, "Config reloaded, Discord bot restarting...");
            }
            case "successemoji", "failureemoji" -> {
                if (a.length < 2) { help(sender); return true; }
                boolean success = a[0].equalsIgnoreCase("successemoji");
                discord.setEmoji(success, a[1],
                        text -> Bukkit.getScheduler().runTask(plugin, () -> send(sender, text)));
            }
            case "role" -> handleRole(sender, a);
            default -> help(sender);
        }
        return true;
    }

    private void handleRole(CommandSender sender, String[] a) {
        if (a.length < 2) { help(sender); return; }
        switch (a[1].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (a.length < 3) { help(sender); return; }
                long id;
                try { id = Long.parseLong(a[2]); } catch (NumberFormatException ex) { send(sender, "Role ID must be a number."); return; }
                int limit = settings.defaultLimit();
                boolean admin = false;
                for (int i = 3; i < a.length; i++) {
                    if (a[i].equalsIgnoreCase("admin")) admin = true;
                    else try { limit = Math.max(0, Integer.parseInt(a[i])); } catch (NumberFormatException ignored) {}
                }
                settings.addRole(id, discord.roleName(id), limit, admin);
                send(sender, settings.msg("role-added", "role", String.valueOf(id),
                        "limit", String.valueOf(limit), "admin", String.valueOf(admin)));
            }
            case "remove" -> {
                if (a.length < 3) { help(sender); return; }
                try {
                    long id = Long.parseLong(a[2]);
                    send(sender, settings.removeRole(id) ? settings.msg("role-removed", "role", a[2]) : settings.msg("role-not-found"));
                } catch (NumberFormatException ex) {
                    send(sender, "Role ID must be a number.");
                }
            }
            case "list" -> {
                List<Settings.RoleInfo> roles = settings.roles();
                if (roles.isEmpty()) { send(sender, "No roles configured (default limit " + settings.defaultLimit() + ")."); return; }
                for (Settings.RoleInfo r : roles) {
                    send(sender, "&f" + r.name() + " &8(" + r.id() + ") &7- " + (r.admin() ? "admin" : "limit " + r.limit()));
                }
            }
            default -> help(sender);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.addAll(List.of("add", "remove", "list", "reload", "successemoji", "failureemoji", "role"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("remove")) {
            store.all().forEach(e -> out.add(e.name()));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("role")) {
            out.addAll(List.of("add", "remove", "list"));
        }
        String prefix = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(prefix));
        return out;
    }
}

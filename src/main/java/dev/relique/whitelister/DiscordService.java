package dev.relique.whitelister;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.UserSnowflake;
import net.dv8tion.jda.api.entities.emoji.CustomEmoji;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.guild.GuildJoinEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandGroupData;
import net.dv8tion.jda.api.requests.GatewayIntent;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;

public final class DiscordService extends ListenerAdapter {
    private final Settings s;
    private final WhitelistStore store;
    private final WhitelistActions actions;
    private final Logger log;
    private volatile JDA jda;

    public DiscordService(Settings s, WhitelistStore store, WhitelistActions actions, Logger log) {
        this.s = s;
        this.store = store;
        this.actions = actions;
        this.log = log;
    }

    // ------------------------------------------------------------ lifecycle

    /** Blocking - run off the main thread. */
    public void start() {
        String token = s.token();
        if (token.isEmpty() || token.equals("YOUR_BOT_TOKEN_HERE")) {
            log.warning("No bot-token set in config.yml - Discord bot disabled.");
            return;
        }
        if (s.guildId() == 0L) {
            log.warning("No guild-id set in config.yml - Discord bot disabled (it must be locked to one server).");
            return;
        }
        try {
            jda = JDABuilder.createLight(token, EnumSet.of(
                            GatewayIntent.GUILD_MESSAGES, GatewayIntent.MESSAGE_CONTENT))
                    .addEventListeners(this)
                    .build();
            jda.awaitReady();
        } catch (Exception ex) {
            log.severe("Discord bot failed to start: " + ex.getMessage()
                    + " (check the token and that MESSAGE CONTENT INTENT is enabled in the Developer Portal)");
            jda = null;
            return;
        }
        enforceGuildLock();
        Guild home = jda.getGuildById(s.guildId());
        if (home == null) {
            log.warning("Bot is not in your guild " + s.guildId() + " - invite it there.");
        } else {
            registerCommands(home);
        }
        jda.updateCommands().queue(); // wipe any global commands
        log.info("Discord bot online as " + jda.getSelfUser().getName());
    }

    public void stop() {
        JDA j = jda;
        jda = null;
        if (j == null) return;
        j.shutdown();
        try {
            if (!j.awaitShutdown(5, TimeUnit.SECONDS)) j.shutdownNow();
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------ anti-abuse

    private void enforceGuildLock() {
        long allowed = s.guildId();
        for (Guild g : jda.getGuilds()) {
            if (g.getIdLong() != allowed) leave(g);
        }
    }

    private void leave(Guild g) {
        log.warning("Leaving unauthorized server '" + g.getName() + "' (" + g.getId() + ")");
        g.leave().queue(null, err -> {});
    }

    @Override
    public void onGuildJoin(GuildJoinEvent e) {
        if (e.getGuild().getIdLong() != s.guildId()) {
            leave(e.getGuild());
        } else {
            registerCommands(e.getGuild());
        }
    }

    // ------------------------------------------------------------ commands

    private static SlashCommandData buildCommand() {
        return Commands.slash("whitelist", "Manage the Minecraft whitelist")
                .setGuildOnly(true)
                .addSubcommands(
                        new SubcommandData("add", "Whitelist a Minecraft player")
                                .addOption(OptionType.STRING, "player", "Minecraft username", true),
                        new SubcommandData("remove", "Remove a player from the whitelist")
                                .addOption(OptionType.STRING, "player", "Minecraft username", true),
                        new SubcommandData("list", "Show whitelisted players"),
                        new SubcommandData("success-emoji", "Set the success emoji (staff)")
                                .addOption(OptionType.STRING, "emoji", "Unicode or a custom emoji from this server", true),
                        new SubcommandData("failure-emoji", "Set the failure emoji (staff)")
                                .addOption(OptionType.STRING, "emoji", "Unicode or a custom emoji from this server", true))
                .addSubcommandGroups(new SubcommandGroupData("role", "Manage whitelist roles (staff)")
                        .addSubcommands(
                                new SubcommandData("add", "Add or update a role")
                                        .addOptions(
                                                new OptionData(OptionType.ROLE, "role", "Discord role", true),
                                                new OptionData(OptionType.INTEGER, "limit", "Max players this role can whitelist", false).setMinValue(0),
                                                new OptionData(OptionType.BOOLEAN, "admin", "Unlimited + can remove anyone's players", false)),
                                new SubcommandData("remove", "Remove a role")
                                        .addOptions(new OptionData(OptionType.ROLE, "role", "Discord role", true)),
                                new SubcommandData("list", "List configured roles")));
    }

    private static SlashCommandData buildWhitelistedCommand() {
        return Commands.slash("whitelisted", "Staff: manage whitelisted members")
                .setGuildOnly(true)
                .addSubcommands(new SubcommandData("remove", "Remove ALL players a member whitelisted")
                        .addOptions(new OptionData(OptionType.USER, "user", "The Discord member", true)));
    }

    private void registerCommands(Guild g) {
        g.updateCommands().addCommands(buildCommand(), buildWhitelistedCommand()).queue(null, err -> log.warning("Command registration failed: " + err.getMessage()));
    }

    private void giveRole(long userId) {
        Role role = whitelistRole();
        if (role == null) return;
        Guild g = role.getGuild();
        Member self = g.getSelfMember();
        if (!self.hasPermission(Permission.MANAGE_ROLES)) {
            log.warning("Cannot give the whitelisted role: the bot lacks the Manage Roles permission. "
                    + "Give the bot's role 'Manage Roles' in Server Settings -> Roles.");
            return;
        }
        if (role.isManaged() || role.isPublicRole() || !self.canInteract(role)) {
            log.warning("Cannot give the whitelisted role '" + role.getName() + "': it must be BELOW the bot's highest role "
                    + "(Server Settings -> Roles: drag the bot's role above it) and must not be a bot/integration role.");
            return;
        }
        g.addRoleToMember(UserSnowflake.fromId(userId), role).queue(
                ok -> log.info("Gave role '" + role.getName() + "' to " + userId),
                err -> log.warning("Could not give the whitelisted role to " + userId + ": " + describe(err)));
    }

    static String describe(Throwable err) {
        if (err instanceof net.dv8tion.jda.api.exceptions.ErrorResponseException ex) {
            return ex.getErrorCode() + " " + ex.getMeaning();
        }
        return String.valueOf(err.getMessage());
    }

    /** Takes the role away once the person has no whitelisted accounts left. */
    private void dropRoleIfEmpty(long userId) {
        if (userId == 0L || !store.ownedBy(userId).isEmpty()) return;
        Role role = whitelistRole();
        if (role == null) return;
        role.getGuild().removeRoleFromMember(UserSnowflake.fromId(userId), role)
                .queue(null, err -> log.warning("Could not remove the whitelisted role: " + describe(err)));
    }

    private Role whitelistRole() {
        long rid = s.whitelistedRoleId();
        if (rid == 0L || jda == null) return null;
        Guild g = jda.getGuildById(s.guildId());
        if (g == null) return null;
        Role role = g.getRoleById(rid);
        if (role == null) log.warning("whitelisted-role-id " + rid + " was not found in the server.");
        return role;
    }

    private void dm(long userId, String text) {
        if (!s.dmEnabled() || jda == null) return;
        V2.dm(s, jda, userId, text);
    }

    private void ephemeral(SlashCommandInteractionEvent e, String text) {
        V2.reply(s, e, text, true);
    }

    private boolean isAdmin(Member m) {
        List<Long> roleIds = m.getRoles().stream().map(Role::getIdLong).toList();
        return m.hasPermission(Permission.MANAGE_SERVER) || s.isAdminRole(roleIds) || s.isUnlimitedUser(m.getIdLong());
    }

    @Override
    public void onSlashCommandInteraction(SlashCommandInteractionEvent e) {
        if (e.getName().equals("whitelisted")) { handleWhitelisted(e); return; }
        if (!e.getName().equals("whitelist")) return;
        Guild g = e.getGuild();
        Member m = e.getMember();
        if (g == null || m == null || g.getIdLong() != s.guildId()) {
            ephemeral(e, s.msg("wrong-guild"));
            return;
        }
        String sub = e.getSubcommandName();
        if (sub == null) return;

        List<Long> roleIds = m.getRoles().stream().map(Role::getIdLong).toList();
        boolean manager = m.hasPermission(Permission.MANAGE_SERVER);
        boolean admin = manager || s.isAdminRole(roleIds) || s.isUnlimitedUser(m.getIdLong());

        if ("role".equals(e.getSubcommandGroup())) {
            if (!manager) {
                ephemeral(e, s.failureEmoji() + " " + s.msg("no-permission"));
                return;
            }
            handleRole(e, sub);
            return;
        }

        switch (sub) {
            case "add" -> {
                String name = Objects.requireNonNull(e.getOption("player")).getAsString().trim();
                int limit = s.limitFor(m.getIdLong(), admin, roleIds);
                WhitelistActions.Result r = actions.add(name, m.getIdLong(), limit);
                V2.reply(s, e, (r.ok() ? s.successEmoji() : s.failureEmoji()) + " " + r.text(), s.ephemeral() || !r.ok());
                if (r.ok()) { giveRole(m.getIdLong()); dm(e.getUser().getIdLong(), actions.dmText(name, m.getIdLong(), limit)); }
            }
            case "remove" -> {
                String name = Objects.requireNonNull(e.getOption("player")).getAsString().trim();
                WhitelistStore.Entry before = store.get(name);
                long entryOwner = before == null ? 0L : before.owner();
                WhitelistActions.Result r = actions.remove(name, m.getIdLong(), admin);
                if (r.ok()) dropRoleIfEmpty(entryOwner);
                V2.reply(s, e, (r.ok() ? s.successEmoji() : s.failureEmoji()) + " " + r.text(), s.ephemeral() || !r.ok());
            }
            case "list" -> {
                List<WhitelistStore.Entry> list = admin ? store.all() : store.ownedBy(m.getIdLong());
                List<String> pages = buildPages(list, admin);
                V2.reply(s, e, pages.get(0), true, pages.size() > 1 ? V2.pager(0, pages.size(), m.getIdLong()) : null);
            }
            case "success-emoji", "failure-emoji" -> {
                if (!manager) {
                    ephemeral(e, s.failureEmoji() + " " + s.msg("no-permission"));
                    return;
                }
                boolean success = sub.equals("success-emoji");
                String raw = Objects.requireNonNull(e.getOption("emoji")).getAsString().trim();
                e.deferReply(true).queue(hook -> setEmoji(success, raw, text -> V2.editOriginal(s, e, text)));
            }
            default -> ephemeral(e, "Unknown subcommand.");
        }
    }

    private void handleRole(SlashCommandInteractionEvent e, String sub) {
        switch (sub) {
            case "add" -> {
                Role role = Objects.requireNonNull(e.getOption("role")).getAsRole();
                int limit = e.getOption("limit") != null ? e.getOption("limit").getAsInt() : s.defaultLimit();
                boolean admin = e.getOption("admin") != null && e.getOption("admin").getAsBoolean();
                s.addRole(role.getIdLong(), role.getName(), limit, admin);
                ephemeral(e, s.successEmoji() + " " + s.msg("role-added", "role", role.getAsMention(),
                        "limit", String.valueOf(limit), "admin", String.valueOf(admin)));
            }
            case "remove" -> {
                Role role = Objects.requireNonNull(e.getOption("role")).getAsRole();
                boolean ok = s.removeRole(role.getIdLong());
                ephemeral(e, ok ? s.successEmoji() + " " + s.msg("role-removed", "role", role.getAsMention())
                        : s.failureEmoji() + " " + s.msg("role-not-found"));
            }
            case "list" -> {
                StringBuilder sb = new StringBuilder("**Whitelist roles** (default limit: " + s.defaultLimit() + ")\n");
                List<Settings.RoleInfo> roles = s.roles();
                if (roles.isEmpty()) sb.append("_none configured_");
                for (Settings.RoleInfo r : roles) {
                    sb.append("<@&").append(r.id()).append("> - ")
                            .append(r.admin() ? "admin (unlimited)" : "limit " + r.limit()).append('\n');
                }
                ephemeral(e, sb.toString());
            }
            default -> ephemeral(e, "Unknown subcommand.");
        }
    }

    private static final int PAGE_ENTRIES = 15;
    private static final int PAGE_CHARS = 3400;

    /** Splits the list into pages (never empty). Each page is a ready-to-send text. */
    private List<String> buildPages(List<WhitelistStore.Entry> list, boolean showOwner) {
        if (list.isEmpty()) return List.of(s.msg("list-empty"));
        List<List<String>> chunks = new java.util.ArrayList<>();
        List<String> cur = new java.util.ArrayList<>();
        int chars = 0;
        for (WhitelistStore.Entry en : list) {
            String line = "- `" + en.name() + "`" + (showOwner && en.owner() != 0L ? " by <@" + en.owner() + ">" : "") + "\n";
            if (!cur.isEmpty() && (cur.size() >= PAGE_ENTRIES || chars + line.length() > PAGE_CHARS)) {
                chunks.add(cur);
                cur = new java.util.ArrayList<>();
                chars = 0;
            }
            cur.add(line);
            chars += line.length();
        }
        if (!cur.isEmpty()) chunks.add(cur);
        List<String> pages = new java.util.ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            StringBuilder sb = new StringBuilder("**Whitelisted players (" + list.size() + ")**");
            if (chunks.size() > 1) sb.append(" - page ").append(i + 1).append("/").append(chunks.size());
            sb.append('\n');
            for (String line : chunks.get(i)) sb.append(line);
            pages.add(sb.toString());
        }
        return pages;
    }

    @Override
    public void onButtonInteraction(ButtonInteractionEvent e) {
        String id = e.getComponentId();
        if (!id.startsWith(V2.PAGE_PREFIX)) return;
        String iid = e.getInteraction().getId();
        String token = e.getToken();
        Guild g = e.getGuild();
        Member m = e.getMember();
        if (g == null || m == null || g.getIdLong() != s.guildId()) {
            V2.replyRaw(s, iid, token, s.msg("wrong-guild"), true, null);
            return;
        }
        String[] parts = id.substring(V2.PAGE_PREFIX.length()).split(":");
        try {
            int page = Integer.parseInt(parts[0]);
            long owner = Long.parseLong(parts[1]);
            if (owner != m.getIdLong()) {
                V2.replyRaw(s, iid, token, s.failureEmoji() + " " + s.msg("no-permission"), true, null);
                return;
            }
            boolean admin = isAdmin(m);
            List<WhitelistStore.Entry> list = admin ? store.all() : store.ownedBy(m.getIdLong());
            List<String> pages = buildPages(list, admin);
            page = Math.max(0, Math.min(page, pages.size() - 1));
            V2.update(s, iid, token, pages.get(page), pages.size() > 1 ? V2.pager(page, pages.size(), owner) : null);
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException ex) {
            e.deferEdit().queue(null, err -> {});
        }
    }

    // ------------------------------------------------------------ /whitelisted

    private void handleWhitelisted(SlashCommandInteractionEvent e) {
        Guild g = e.getGuild();
        Member m = e.getMember();
        if (g == null || m == null || g.getIdLong() != s.guildId()) {
            ephemeral(e, s.msg("wrong-guild"));
            return;
        }
        if (!"remove".equals(e.getSubcommandName())) { ephemeral(e, "Unknown subcommand."); return; }
        if (!isAdmin(m)) {
            ephemeral(e, s.failureEmoji() + " " + s.msg("no-permission"));
            return;
        }
        long target = Objects.requireNonNull(e.getOption("user")).getAsUser().getIdLong();
        String mention = "<@" + target + ">";
        List<WhitelistStore.Entry> removed = actions.removeAllOwnedBy(target);
        if (removed.isEmpty()) {
            V2.reply(s, e, s.msg("remove-user-none", "user", mention), true);
            return;
        }
        String players = removed.stream().map(en -> "`" + en.name() + "`").collect(java.util.stream.Collectors.joining(", "));
        String[] kv = {"user", mention, "staff", m.getAsMention(), "players", players, "count", String.valueOf(removed.size())};
        dropRoleIfEmpty(target);
        V2.reply(s, e, s.msg("remove-user-done", kv), false); // public, not ephemeral
        if (jda != null) V2.dm(s, jda, target, s.msg("dm-removed-all", kv));
    }

    // ------------------------------------------------------------ emojis

    private static Emoji parseEmoji(String raw) {
        try {
            Emoji emoji = Emoji.fromFormatted(raw);
            if (emoji instanceof CustomEmoji) return emoji;
            // Unicode: reject plain words
            if (raw.isBlank() || raw.length() > 16 || raw.codePoints().anyMatch(Character::isLetter)) return null;
            return emoji;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Validates + saves an emoji. Custom emojis must belong to the home server. Callback may run on any thread. */
    public void setEmoji(boolean success, String raw, Consumer<String> done) {
        Emoji emoji = parseEmoji(raw);
        if (emoji == null) {
            done.accept(s.msg("emoji-invalid"));
            return;
        }
        if (emoji instanceof CustomEmoji ce) {
            JDA j = jda;
            Guild g = j == null ? null : j.getGuildById(s.guildId());
            if (g == null) {
                done.accept(s.msg("bot-offline"));
                return;
            }
            g.retrieveEmojiById(ce.getIdLong()).queue(
                    ok -> {
                        s.setEmoji(success, emoji.getFormatted());
                        done.accept(s.msg("emoji-set", "emoji", emoji.getFormatted()));
                    },
                    err -> done.accept(s.msg("emoji-not-in-guild")));
        } else {
            s.setEmoji(success, emoji.getFormatted());
            done.accept(s.msg("emoji-set", "emoji", emoji.getFormatted()));
        }
    }

    public String roleName(long id) {
        JDA j = jda;
        Guild g = j == null ? null : j.getGuildById(s.guildId());
        Role r = g == null ? null : g.getRoleById(id);
        return r != null ? r.getName() : "role-" + id;
    }

    // ------------------------------------------------------------ channel mode

    private void react(Message msg, boolean success) {
        String raw = success ? s.successEmoji() : s.failureEmoji();
        Emoji emoji;
        try {
            emoji = Emoji.fromFormatted(raw);
        } catch (Exception ex) {
            emoji = Emoji.fromUnicode(success ? "✅" : "⛔");
        }
        msg.addReaction(emoji).queue(null, err -> {});
    }

    @Override
    public void onMessageReceived(MessageReceivedEvent e) {
        if (!e.isFromGuild() || e.getAuthor().isBot()) return;
        if (e.getGuild().getIdLong() != s.guildId()) return;
        long channel = s.channelId();
        if (channel == 0L || e.getChannel().getIdLong() != channel) return;
        Member m = e.getMember();
        if (m == null) return;
        String name = e.getMessage().getContentRaw().trim();
        if (name.isEmpty()) return;

        List<Long> roleIds = m.getRoles().stream().map(Role::getIdLong).toList();
        int limit = s.typedLimitFor(roleIds); // typing names always follows the configured limit; staff use /whitelist add for extra

        WhitelistActions.Result r = actions.add(name, m.getIdLong(), limit);
        react(e.getMessage(), r.ok());
        if (r.ok()) { giveRole(m.getIdLong()); dm(m.getIdLong(), actions.dmText(name, m.getIdLong(), limit)); }
        if (!r.ok()) V2.channelReply(s, e.getChannel().getIdLong(), e.getMessageIdLong(), (r.ok() ? s.successEmoji() : s.failureEmoji()) + " " + r.text(), s.deleteAfter());
    }
}

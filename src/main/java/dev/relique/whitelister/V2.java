package dev.relique.whitelister;

import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.utils.data.DataArray;
import net.dv8tion.jda.api.utils.data.DataObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.logging.Logger;

/**
 * Sends Components V2 containers (same look as the Relique bot) straight through the Discord REST API,
 * so it works with any JDA version. Text only, no side line unless replies.accent-color is set.
 */
public final class V2 {
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final Logger LOG = Logger.getLogger("ReliqueWhitelister");
    private static final String API = "https://discord.com/api/v10";
    private static final int V2_FLAG = 1 << 15;   // IS_COMPONENTS_V2
    private static final int EPHEMERAL = 1 << 6;

    private V2() {}

    private static DataArray components(Settings s, String text) {
        return components(s, text, null);
    }

    private static DataArray components(Settings s, String text, DataObject actionRow) {
        if (text.length() > 3900) text = text.substring(0, 3900);
        DataObject td = DataObject.empty().put("type", 10).put("content", text);
        DataArray children = DataArray.empty().add(td);
        if (actionRow != null) children.add(actionRow);
        DataObject box = DataObject.empty().put("type", 17).put("components", children);
        java.awt.Color c = s.accentColor();
        if (c != null) box.put("accent_color", c.getRGB() & 0xFFFFFF);
        return DataArray.empty().add(box);
    }

    private static java.util.concurrent.CompletableFuture<HttpResponse<String>> send(String method, String url, String authToken, DataObject body) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body.toString()));
        if (authToken != null) b.header("Authorization", "Bot " + authToken);
        return HTTP.sendAsync(b.build(), HttpResponse.BodyHandlers.ofString()).whenComplete((r, ex) -> {
            if (ex != null) LOG.warning("Discord request failed: " + ex.getMessage());
            else if (r.statusCode() >= 300) LOG.warning("Discord request failed (" + r.statusCode() + "): " + r.body());
        });
    }

    /** First reply to a slash command. */
    public static void reply(Settings s, SlashCommandInteractionEvent e, String text, boolean ephemeral) {
        replyRaw(s, e.getInteraction().getId(), e.getToken(), text, ephemeral, null);
    }

    /** First reply to a slash command, with an action row (buttons) inside the container. */
    public static void reply(Settings s, SlashCommandInteractionEvent e, String text, boolean ephemeral, DataObject actionRow) {
        replyRaw(s, e.getInteraction().getId(), e.getToken(), text, ephemeral, actionRow);
    }

    /** Reply to any interaction (slash command or button click). */
    public static void replyRaw(Settings s, String interactionId, String token, String text, boolean ephemeral, DataObject actionRow) {
        DataObject data = DataObject.empty()
                .put("flags", V2_FLAG | (ephemeral ? EPHEMERAL : 0))
                .put("components", components(s, text, actionRow));
        DataObject body = DataObject.empty().put("type", 4).put("data", data);
        send("POST", API + "/interactions/" + interactionId + "/" + token + "/callback", null, body);
    }

    /** Edits the message a button was clicked on (used for page switching). */
    public static void update(Settings s, String interactionId, String token, String text, DataObject actionRow) {
        DataObject data = DataObject.empty()
                .put("flags", V2_FLAG)
                .put("components", components(s, text, actionRow));
        DataObject body = DataObject.empty().put("type", 7).put("data", data);
        send("POST", API + "/interactions/" + interactionId + "/" + token + "/callback", null, body);
    }

    // ------------------------------------------------------------ buttons

    public static final String PAGE_PREFIX = "wlpage:";

    private static DataObject button(String id, String label, boolean disabled) {
        return DataObject.empty().put("type", 2).put("style", 2)
                .put("label", label).put("custom_id", id).put("disabled", disabled);
    }

    /** Previous / page indicator / Next buttons. {@code owner} is the only person who may click them. */
    public static DataObject pager(int page, int pages, long owner) {
        DataArray row = DataArray.empty()
                .add(button(PAGE_PREFIX + (page - 1) + ":" + owner, "\u25C0 Previous", page <= 0))
                .add(button(PAGE_PREFIX + "noop:" + owner, (page + 1) + " / " + pages, true))
                .add(button(PAGE_PREFIX + (page + 1) + ":" + owner, "Next \u25B6", page >= pages - 1));
        return DataObject.empty().put("type", 1).put("components", row);
    }

    /** Fills in a reply that was started with deferReply(). */
    public static void editOriginal(Settings s, SlashCommandInteractionEvent e, String text) {
        DataObject body = DataObject.empty()
                .put("flags", V2_FLAG)
                .put("components", components(s, text));
        send("PATCH", API + "/webhooks/" + e.getJDA().getSelfUser().getId() + "/" + e.getToken() + "/messages/@original", null, body);
    }

    /** Reply to a message in a channel, without pinging. */
    public static void channelReply(Settings s, long channelId, long messageId, String text, int deleteAfterSeconds) {
        DataObject body = DataObject.empty()
                .put("flags", V2_FLAG)
                .put("components", components(s, text))
                .put("message_reference", DataObject.empty().put("message_id", String.valueOf(messageId)))
                .put("allowed_mentions", DataObject.empty().put("parse", DataArray.empty()));
        post(s, channelId, body, deleteAfterSeconds);
    }

    /** Private message to a user (logged and skipped if their DMs are closed). */
    public static void dm(Settings s, net.dv8tion.jda.api.JDA jda, long userId, String text) {
        jda.openPrivateChannelById(userId).queue(pc -> {
            DataObject body = DataObject.empty().put("flags", V2_FLAG).put("components", components(s, text));
            post(s, pc.getIdLong(), body, 0);
        }, err -> LOG.warning("Could not DM " + userId + ": " + DiscordService.describe(err)
                + " (the member probably has 'Direct Messages' from server members turned off)"));
    }

    private static void post(Settings s, long channelId, DataObject body, int deleteAfterSeconds) {
        send("POST", API + "/channels/" + channelId + "/messages", s.token(), body).thenAccept(r -> {
            if (deleteAfterSeconds <= 0 || r.statusCode() >= 300) return;
            try {
                String id = DataObject.fromJson(r.body()).getString("id");
                java.util.concurrent.CompletableFuture.delayedExecutor(deleteAfterSeconds, java.util.concurrent.TimeUnit.SECONDS)
                        .execute(() -> send("DELETE", API + "/channels/" + channelId + "/messages/" + id, s.token(), DataObject.empty()));
            } catch (Exception ex) { LOG.warning("Could not schedule delete: " + ex.getMessage()); }
        });
    }
}

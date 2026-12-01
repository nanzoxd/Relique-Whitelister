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
        if (text.length() > 3900) text = text.substring(0, 3900);
        DataObject td = DataObject.empty().put("type", 10).put("content", text);
        DataObject box = DataObject.empty().put("type", 17).put("components", DataArray.empty().add(td));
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
        DataObject data = DataObject.empty()
                .put("flags", V2_FLAG | (ephemeral ? EPHEMERAL : 0))
                .put("components", components(s, text));
        DataObject body = DataObject.empty().put("type", 4).put("data", data);
        send("POST", API + "/interactions/" + e.getInteraction().getId() + "/" + e.getToken() + "/callback", null, body);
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

    /** Private message to a user (silently ignored if their DMs are closed). */
    public static void dm(Settings s, net.dv8tion.jda.api.JDA jda, long userId, String text) {
        jda.openPrivateChannelById(userId).queue(pc -> {
            DataObject body = DataObject.empty().put("flags", V2_FLAG).put("components", components(s, text));
            post(s, pc.getIdLong(), body, 0);
        }, err -> {});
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

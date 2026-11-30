package xyz.zcraft.dg.osu;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.gson.Gson;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import xyz.zcraft.dg.osu.data.Event;
import xyz.zcraft.dg.osu.data.EventData;
import xyz.zcraft.dg.osu.data.EventType;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;

final class Handler {
    private static final Logger LOG = LogManager.getLogger(Handler.class);
    private static final Gson GSON = new Gson();
    private final HttpClient httpClient = HttpClient.newBuilder().build();
    private final String reportUrl;
    private final String reportToken;
    private String lastState;
    private volatile double lastPp = Double.NaN;
    private volatile int lastCombo = -1;
    private volatile int lastMisses = -1;

    public Handler(String reportUrl, String reportToken) {
        this.reportUrl = reportUrl;
        this.reportToken = reportToken;
    }

    public void onMessage(String stream, JsonNode data) {
        if (!stream.equals("/websocket/v2")) {
            LOG.trace("{} received {}", stream, data);
            return;
        }
        String state = data.at("/state/name").asText("");
        if (!state.isEmpty() && !state.equals(lastState)) {
            LOG.info("State {} | player={} | map={}", state,
                    data.at("/profile/name").asText("?"), data.at("/beatmap/title").asText("?"));
            lastState = state;
        }

        if (!"play".equals(state)) {
            lastCombo = -1;
            lastPp = Double.NaN;
            lastMisses = -1;
            return;
        }

        final int nowMisses = data.at("/play/hits/0").asInt(0);
        final int nowCombo = data.at("/play/combo/current").asInt(0);
        final int maxCombo = data.at("/play/combo/max").asInt(0);
        final double nowPp = data.at("/play/pp/current").asDouble(0.0);
        final double maxPp = data.at("/play/pp/maxAchievable").asDouble(0.0);

        var eventData = new EventData(
                Math.max(lastCombo - nowCombo, 0),
                Math.max(lastPp - nowPp, 0.0),
                Math.max(maxCombo, 0),
                Math.max(maxPp, 0.0)
        );

        if (nowMisses > lastMisses && lastMisses != -1) {
            report(Event.create(EventType.HIT_MISS, eventData));
        }
//        else if (nowCombo < lastCombo && lastCombo != -1) {
//            report(Event.create(EventType.COMBO_BREAK, eventData));
//        }

        lastMisses = nowMisses;
        lastCombo = nowCombo;
        lastPp = nowPp;
    }

    private void report(Event event) {
        try {
            var request = HttpRequest.newBuilder(URI.create(reportUrl))
                    .header("Authorization", "Bearer " + reportToken)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(GSON.toJsonTree(event).toString()))
                    .build();
            httpClient.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
            LOG.info("Reported {}", event);
        } catch (Exception e) {
            LOG.error("Failed to report", e);
        }
    }
}

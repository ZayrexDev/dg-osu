package xyz.zcraft.dg.osu;

import com.fasterxml.jackson.databind.JsonNode;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

final class Gameplay {
    private static final Logger LOG = LogManager.getLogger(Gameplay.class);
    private String lastState;

    void onFieldChange(String stream, String path, JsonNode previous, JsonNode current) {
        LOG.info("{} {}: {} -> {}", stream, path,
                previous.isMissingNode() ? "<missing>" : previous,
                current.isMissingNode() ? "<missing>" : current);
    }

    void onMessage(String stream, JsonNode data) {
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
    }
}

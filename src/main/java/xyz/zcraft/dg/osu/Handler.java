package xyz.zcraft.dg.osu;

import com.fasterxml.jackson.databind.JsonNode;
import xyz.zcraft.dg.controller.ControllerClient;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import xyz.zcraft.dg.controller.data.*;

import java.util.List;

final class Handler {
    private static final Logger LOG = LogManager.getLogger(Handler.class);
    private final ControllerClient controller;
    private String lastState;
    private volatile double lastPp = Double.NaN;
    private volatile int lastCombo = -1;
    private volatile int lastMisses = -1;

    public Handler(ControllerClient controller) {
        this.controller = controller;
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
        if (nowMisses > lastMisses && lastMisses != -1) {
            int comboLoss = Math.max(lastCombo - nowCombo, 0);
            double ppLoss = Math.max(lastPp - nowPp, 0.0);
            if (comboLoss > 0 || ppLoss > 0) {
                var intensities = controller.intensities();
                int intensity = intensities.clamp((double) comboLoss / Math.max(maxCombo, 0) * 2 * intensities.base());
                String channel = controller.channel();
                var operations = List.of(
                        new Operation(OperationType.SET_TEMP_INTENSITY, new TemporaryIntensity(intensity, 500, channel)),
                        new Operation(OperationType.SEND_PULSE, new Pulse(Pulses.EXTRUSTION, 500, channel)));
                report(operations);
            }
        }

        lastMisses = nowMisses;
        lastCombo = nowCombo;
        lastPp = nowPp;
    }

    private void report(List<Operation> operations) {
        try {
            var response = controller.send(operations);
            response.ifPresent(result -> {
                if (result.statusCode() >= 400) LOG.error("Backend returned HTTP {}", result.statusCode());
                else LOG.info("Sent {}", operations);
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOG.error("Failed to report", e);
        }
    }
}

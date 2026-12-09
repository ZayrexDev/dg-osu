package xyz.zcraft.dg.osu;

import com.fasterxml.jackson.databind.JsonNode;
import xyz.zcraft.dg.controller.ControllerClient;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import xyz.zcraft.dg.controller.data.*;

import java.util.List;

final class Handler {
    static final String GAMEPLAY_STREAM = "/websocket/v2";
    private static final Logger LOG = LogManager.getLogger(Handler.class);
    private final ControllerClient controller;
    private final OverlayServer overlay;
    private volatile String lastState;
    private volatile double lastPp = Double.NaN;
    private volatile int lastCombo = -1;
    private volatile int lastMisses = -1;

    public Handler(ControllerClient controller, OverlayServer overlay) {
        this.controller = controller;
        this.overlay = overlay;
    }

    public void onMessage(String stream, JsonNode data) {
        if (!stream.equals(GAMEPLAY_STREAM)) {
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
            if (overlay != null) overlay.setNextIntensity(null);
            lastCombo = -1;
            lastPp = Double.NaN;
            lastMisses = -1;
            return;
        }

        final int nowMisses = data.at("/play/hits/0").asInt(0);
        final int nowCombo = data.at("/play/combo/current").asInt(0);
        final int maxCombo = data.at("/beatmap/stats/maxCombo").asInt(0);
        final double nowPp = data.at("/play/pp/current").asDouble(0.0);
        if (overlay != null) {
            overlay.setNextIntensity(maxCombo > 0 ? intensityFor(nowCombo, maxCombo) : null);
        }
        if (nowMisses > lastMisses && lastMisses != -1) {
            int comboLoss = Math.max(lastCombo - nowCombo, 0);
            double ppLoss = Math.max(lastPp - nowPp, 0.0);
            if (comboLoss > 0 || ppLoss > 0) {
                int intensity = intensityFor(comboLoss, maxCombo);
                String channel = controller.channel();
                report(new TemporaryIntensity(intensity, 500, channel), new Pulse(Pulses.EXTRUSTION, 500, channel));
            }
        }

        lastMisses = nowMisses;
        lastCombo = nowCombo;
        lastPp = nowPp;
    }

    private int intensityFor(int comboLoss, int maxCombo) {
        final var intensities = controller.intensities();
        final double frac = ((double) comboLoss / Math.max(maxCombo, 0)) * 4;
        final double val = intensities.min() + (intensities.max() - intensities.min()) * frac;
        return intensities.clamp(intensities.base() * frac);
    }

    private void report(TemporaryIntensity intensity, Pulse pulse) {
        var operations = List.of(
                new Operation(OperationType.SET_TEMP_INTENSITY, intensity),
                new Operation(OperationType.SEND_PULSE, pulse)
        );
        try {
            var response = controller.send(operations);
            response.ifPresent(result -> {
                if (result.statusCode() >= 400) LOG.error("Backend returned HTTP {}", result.statusCode());
                else {
                    if (overlay != null && result.statusCode() >= 200 && result.statusCode() < 300) {
                        overlay.pulseAccepted(intensity.intensity(), pulse.duration());
                    }
                    LOG.info("Sent {}", operations);
                }
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOG.error("Failed to report", e);
        }
    }
}

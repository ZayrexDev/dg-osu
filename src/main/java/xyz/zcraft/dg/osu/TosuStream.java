package xyz.zcraft.dg.osu;

import xyz.zcraft.dg.controller.ControllerClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;

final class TosuStream implements WebSocket.Listener {
    static final ObjectMapper JSON = new ObjectMapper();
    private static final Logger LOG = LogManager.getLogger(TosuStream.class);
    private final String stream;
    private final Handler handler;
    private final StringBuilder buffer = new StringBuilder();
    private final CompletableFuture<Void> disconnected = new CompletableFuture<>();

    private TosuStream(String stream, Handler handler) {
        this.stream = stream;
        this.handler = handler;
    }

    static void follow(HttpClient client, Config config, String path, ControllerClient controller, OverlayServer overlay) {
        String scheme = config.server().getScheme().equals("https") ? "wss" : "ws";
        URI url = URI.create(scheme + "://" + config.server().getRawAuthority() + path);
        try {
            while (!Thread.currentThread().isInterrupted()) {
                TosuStream listener = new TosuStream(path, new Handler(controller, overlay));
                WebSocket socket = null;
                var opening = client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10))
                        .buildAsync(url, listener);
                try {
                    socket = opening.get();
                    LOG.info("Connected to {}", url);
                    listener.disconnected.get();
                } catch (ExecutionException e) {
                    LOG.warn("{} disconnected: {}", url, e.getCause().toString());
                    LOG.debug("Connection failure", e.getCause());
                } finally {
                    opening.thenAccept(WebSocket::abort);
                    opening.cancel(true);
                    if (socket != null) socket.abort();
                    if (overlay != null && path.equals(Handler.GAMEPLAY_STREAM)) overlay.setNextIntensity(null);
                }
                //noinspection BusyWait
                Thread.sleep(config.retrySeconds() * 1000L);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public CompletionStage<?> onText(WebSocket socket, CharSequence part, boolean last) {
        if (part.length() > 32 * 1024 * 1024 - buffer.length()) {
            disconnected.completeExceptionally(new IllegalArgumentException("Text message exceeds 32 Mi characters"));
            socket.abort();
            return null;
        }
        buffer.append(part);
        if (last) {
            try {
                var data = JSON.readTree(buffer.toString());
                if (data != null) {
                    handler.onMessage(stream, data);
                }
            } catch (Exception e) {
                LOG.warn("Skipping message on {}", stream, e);
            } finally {
                buffer.setLength(0);
            }
        }
        socket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket socket, int status, String reason) {
        LOG.info("{} closed ({}): {}", stream, status, reason);
        disconnected.complete(null);
        return null;
    }

    @Override
    public void onError(WebSocket socket, Throwable error) {
        disconnected.completeExceptionally(error);
    }
}

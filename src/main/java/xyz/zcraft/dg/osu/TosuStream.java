package dev.tosuplugin;

import com.fasterxml.jackson.core.JsonPointer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private static final Logger LOG = LogManager.getLogger(TosuStream.class);
    static final ObjectMapper JSON = new ObjectMapper();
    private final String stream;
    private final Gameplay gameplay = new Gameplay();
    private final StringBuilder buffer = new StringBuilder();
    private final CompletableFuture<Void> disconnected = new CompletableFuture<>();

    private final Map<JsonPointer, JsonNode> fields = new LinkedHashMap<>();

    private TosuStream(String stream, List<String> paths) {
        for (String path : paths) fields.put(JsonPointer.compile(path), MissingNode.getInstance());
        this.stream = stream;
    }

    static void follow(HttpClient client, Config config, String path) {
        String scheme = config.server().getScheme().equals("https") ? "wss" : "ws";
        URI url = URI.create(scheme + "://" + config.server().getRawAuthority() + path);
        try {
            while (!Thread.currentThread().isInterrupted()) {
                TosuStream listener = new TosuStream(path, config.fields().getOrDefault(path, List.of()));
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
                }
                Thread.sleep(config.retrySeconds() * 1000L);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public CompletionStage<?> onText(WebSocket socket, CharSequence part, boolean last) {
        if (part.length() > 8 * 1024 * 1024 - buffer.length()) {
            disconnected.completeExceptionally(new IllegalArgumentException("Text message exceeds 8 Mi characters"));
            socket.abort();
            return null;
        }
        buffer.append(part);
        if (last) {
            try {
                var data = JSON.readTree(buffer.toString());
                if (data != null) {
                    dispatchFields(data);
                    gameplay.onMessage(stream, data);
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

    private void dispatchFields(JsonNode data) {
        for (var field : fields.entrySet()) {
            JsonNode current = data.at(field.getKey());
            if (current.equals(field.getValue())) continue;
            JsonNode previous = field.setValue(current.deepCopy());
            try {
                gameplay.onFieldChange(stream, field.getKey().toString(), previous, current.deepCopy());
            } catch (RuntimeException e) {
                LOG.warn("Field handler failed for {} {}", stream, field.getKey(), e);
            }
        }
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

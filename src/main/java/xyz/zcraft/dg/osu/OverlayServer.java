package xyz.zcraft.dg.osu;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import xyz.zcraft.dg.controller.data.Intensities;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

final class OverlayServer {
    private final HttpServer server;
    private final String channel;
    private final Supplier<Intensities> intensities;
    private volatile Integer nextIntensity;
    private volatile Trigger lastTrigger;

    OverlayServer(int port, String channel, Supplier<Intensities> intensities) throws IOException {
        this.channel = channel;
        this.intensities = intensities;
        byte[] page;
        try (var resource = OverlayServer.class.getResourceAsStream("/overlay.html")) {
            if (resource == null) throw new IOException("Missing overlay.html");
            page = resource.readAllBytes();
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", exchange -> serve(exchange, page));
        server.start();
    }

    void setNextIntensity(Integer intensity) {
        nextIntensity = intensity;
    }

    void pulseAccepted(int intensity, int durationMillis) {
        lastTrigger = new Trigger(intensity, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(durationMillis));
    }

    void stop() {
        server.stop(0);
    }

    private void serve(HttpExchange exchange, byte[] page) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            boolean status = path.equals("/status");
            if (!status && !path.equals("/") && !path.equals("/overlay.html")) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            if (!exchange.getRequestMethod().equals("GET")) {
                exchange.getResponseHeaders().set("Allow", "GET");
                exchange.sendResponseHeaders(405, -1);
                return;
            }

            byte[] body = status ? TosuStream.JSON.writeValueAsBytes(snapshot()) : page;
            exchange.getResponseHeaders().set("Content-Type", status
                    ? "application/json" : "text/html; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private Status snapshot() {
        Trigger trigger = lastTrigger;
        boolean active = trigger != null && trigger.endsAtNanos() + Duration.ofSeconds(1).toNanos() > System.nanoTime();
        return new Status(channel, active, nextIntensity, trigger == null ? null : trigger.intensity(), intensities.get());
    }

    private record Trigger(int intensity, long endsAtNanos) {
    }

    private record Status(String channel, boolean active, Integer nextIntensity, Integer lastIntensity, Intensities intensities) {
    }
}

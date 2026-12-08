package xyz.zcraft.dg.osu;

import xyz.zcraft.dg.controller.ControllerClient;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.config.Configurator;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class Main {
    private static final Logger LOG = LogManager.getLogger(Main.class);

    static void main(String[] args) {
        try {
            run(args);
        } catch (Exception e) {
            LOG.error("Startup or command failed", e);
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        String usage = "Usage: java -jar tosu-plugin.jar [--config FILE] [snapshot [PATH]]";
        if (args.length == 1 && args[0].equals("--help")) {
            System.out.println(usage);
            return;
        }
        int index = 0;

        Path file = Path.of("config.yml");
        if (args.length >= 2 && args[0].equals("--config")) {
            file = Path.of(args[1]);
            index = 2;
            if (!java.nio.file.Files.isRegularFile(file)) throw new IllegalArgumentException("Missing config: " + file);
        }

        int remaining = args.length - index;
        if (remaining > 2 || (remaining > 0 && !args[index].equals("snapshot"))) {
            throw new IllegalArgumentException(usage);
        }

        Config config = Config.load(file);
        LOG.info("Loaded config: {}", file);
        Configurator.setRootLevel(Level.getLevel(config.logLevel()));

        @SuppressWarnings("resource")
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

        if (remaining > 0) {
            var endpoint = Config.endpoint(remaining == 2 ? args[index + 1] : "/json/v2");
            var request = HttpRequest.newBuilder(config.server().resolve(endpoint)).timeout(Duration.ofSeconds(10)).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200)
                throw new IllegalStateException("HTTP " + response.statusCode() + " from " + endpoint);
            LOG.info(TosuStream.JSON.readTree(response.body()).toPrettyString());
            return;
        }

        @SuppressWarnings("resource")
        var controller = new ControllerClient(file.resolveSibling("controller.properties"));
        var overlay = config.overlayPort() == 0
                ? null
                : new OverlayServer(config.overlayPort(), controller.channel(), controller::intensities);
        if (overlay != null) LOG.info("OBS overlay: http://127.0.0.1:{}/overlay.html", config.overlayPort());
        @SuppressWarnings("resource")
        var workers = Executors.newFixedThreadPool(config.streams().size());

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (overlay != null) overlay.stop();
            workers.shutdownNow();
            try {
                //noinspection ResultOfMethodCallIgnored
                workers.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                controller.close();
            }
        }, "plugin-shutdown"));

        for (String stream : config.streams()) {
            workers.execute(() -> TosuStream.follow(client, config, stream, controller, overlay));
        }

        workers.shutdown();
    }
}

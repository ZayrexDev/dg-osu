package xyz.zcraft.dg.osu;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.apache.logging.log4j.Level;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

@JsonIgnoreProperties({"backendUrl", "backendToken", "channel", "intensities"})
record Config(
        URI server,
        List<String> streams,
        int retrySeconds,
        String logLevel,
        int overlayPort
) {
    Config {
        if (server == null || !List.of("http", "https").contains(server.getScheme())
                || server.getHost() == null || server.getUserInfo() != null || server.getQuery() != null
                || server.getFragment() != null || !List.of("", "/").contains(server.getPath())) {
            throw new IllegalArgumentException("server must be an http(s) origin, e.g. http://localhost:24050");
        }
        streams = List.copyOf(streams);
        if (streams.isEmpty() || new HashSet<>(streams).size() != streams.size()) {
            throw new IllegalArgumentException("streams must contain distinct endpoint paths");
        }
        streams.forEach(Config::endpoint);
        if (retrySeconds < 1 || retrySeconds > 300)
            throw new IllegalArgumentException("retrySeconds must be 1..300");
        if (logLevel == null || Level.getLevel(logLevel) == null)
            throw new IllegalArgumentException("Unknown logLevel: " + logLevel);
        if (overlayPort < 0 || overlayPort > 65535)
            throw new IllegalArgumentException("overlayPort must be 0..65535 (0 disables the overlay)");
    }

    static URI endpoint(String path) {
        URI uri = URI.create(path);
        if (!path.startsWith("/") || path.startsWith("//") || uri.getFragment() != null) {
            throw new IllegalArgumentException("Expected an endpoint path: " + path);
        }
        return uri;
    }

    static Config load(Path path) throws IOException {
        if (!Files.exists(path) && path.equals(Path.of("config.yml"))) {
            try (var defaults = Config.class.getResourceAsStream("/config.yml")) {
                if (defaults != null) {
                    Files.copy(defaults, path);
                }
            }
        }
        return new ObjectMapper(new YAMLFactory())
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .readValue(path.toFile(), Config.class);
    }
}

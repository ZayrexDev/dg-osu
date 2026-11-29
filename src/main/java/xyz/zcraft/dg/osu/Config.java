package dev.tosuplugin;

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
import java.util.Map;
import java.util.LinkedHashMap;

record Config(URI server, List<String> streams, int retrySeconds, String logLevel,
              Map<String, List<String>> fields) {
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
        var validated = new LinkedHashMap<String, List<String>>();
        if (fields != null) {
            for (var entry : fields.entrySet()) {
                if (!streams.contains(entry.getKey())) {
                    throw new IllegalArgumentException("Field subscription stream is disabled: " + entry.getKey());
                }
                var paths = List.copyOf(entry.getValue());
                for (String path : paths) {
                    if (!path.startsWith("/") || path.matches("(?s).*~(?![01]).*")) {
                        throw new IllegalArgumentException("Invalid field JSON Pointer: " + path);
                    }
                }
                if (new HashSet<>(paths).size() != paths.size()) {
                    throw new IllegalArgumentException("Duplicate field subscription on " + entry.getKey());
                }
                validated.put(entry.getKey(), paths);
            }
        }
        fields = Map.copyOf(validated);
        if (retrySeconds < 1 || retrySeconds > 300) throw new IllegalArgumentException("retrySeconds must be 1..300");
        if (logLevel == null || Level.getLevel(logLevel) == null) throw new IllegalArgumentException("Unknown logLevel: " + logLevel);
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
                Files.copy(defaults, path);
            }
        }
        return new ObjectMapper(new YAMLFactory()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .readValue(path.toFile(), Config.class);
    }
}

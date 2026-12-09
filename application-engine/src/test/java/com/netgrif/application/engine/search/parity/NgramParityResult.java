package com.netgrif.application.engine.search.parity;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public record NgramParityResult(String engine,
                                String label,
                                String serverVersion,
                                String serverDistribution,
                                List<String> tokens,
                                Map<String, List<String>> hits) {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path DIRECTORY = Path.of("target", "ngram-parity");
    private static final Pattern VALID_LABEL = Pattern.compile("[A-Za-z0-9._-]+");

    public static String requireValidLabel(String label) {
        if (label == null || !VALID_LABEL.matcher(label).matches()) {
            throw new IllegalArgumentException("Parity label '" + label + "' must match " + VALID_LABEL.pattern());
        }
        return label;
    }

    public static Path fileFor(String label) {
        return DIRECTORY.resolve(requireValidLabel(label) + ".json");
    }

    public static NgramParityResult readFrom(Path file) {
        return JSON.readValue(file.toFile(), NgramParityResult.class);
    }

    public void writeTo(Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        JSON.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), this);
    }
}

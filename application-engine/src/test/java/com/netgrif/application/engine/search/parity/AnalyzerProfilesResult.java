package com.netgrif.application.engine.search.parity;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record AnalyzerProfilesResult(String engine,
                                     String label,
                                     String serverVersion,
                                     String serverDistribution,
                                     Map<String, ProfileOutcome> profiles) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static Path fileFor(String label) {
        return NgramParityResult.fileFor(label + "-profiles");
    }

    public static AnalyzerProfilesResult readFrom(Path file) {
        return JSON.readValue(file.toFile(), AnalyzerProfilesResult.class);
    }

    public void writeTo(Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        JSON.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), this);
    }

    public record ProfileOutcome(Map<String, List<String>> tokens, Map<String, List<String>> hits) {
    }
}

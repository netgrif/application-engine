package com.netgrif.application.engine.search.parity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@EnabledIfEnvironmentVariable(named = "NAE_PARITY_PHASE", matches = "compare-profiles")
class AnalyzerProfilesComparisonTest {

    @Test
    void storedProfileResultsOfTwoRunsAreIdentical() {
        String labelA = requiredEnvironmentVariable("NAE_PARITY_COMPARE_A");
        String labelB = requiredEnvironmentVariable("NAE_PARITY_COMPARE_B");
        assertNotEquals(labelA, labelB, "NAE_PARITY_COMPARE_A and NAE_PARITY_COMPARE_B must name different runs");

        AnalyzerProfilesResult a = load(labelA);
        AnalyzerProfilesResult b = load(labelB);

        List<String> differences = new ArrayList<>();
        for (String profile : union(a.profiles().keySet(), b.profiles().keySet())) {
            AnalyzerProfilesResult.ProfileOutcome outcomeA = a.profiles().get(profile);
            AnalyzerProfilesResult.ProfileOutcome outcomeB = b.profiles().get(profile);
            if (outcomeA == null || outcomeB == null) {
                differences.add("profile " + profile + " is present only in " + (outcomeA == null ? labelB : labelA));
                continue;
            }
            collectDifferences(differences, profile, "tokens (analyzer :: text)", outcomeA.tokens(), outcomeB.tokens(), labelA, labelB);
            collectDifferences(differences, profile, "hit ids (query)", outcomeA.hits(), outcomeB.hits(), labelA, labelB);
        }

        assertTrue(differences.isEmpty(), () -> differences.size() + " differences between " + describe(a) + " and " + describe(b)
                + ":\n" + String.join("\n", differences));
    }

    private static void collectDifferences(List<String> differences, String profile, String kind,
                                           Map<String, List<String>> valuesA, Map<String, List<String>> valuesB,
                                           String labelA, String labelB) {
        for (String key : union(valuesA.keySet(), valuesB.keySet())) {
            List<String> a = valuesA.get(key);
            List<String> b = valuesB.get(key);
            if (!Objects.equals(a, b)) {
                differences.add("profile " + profile + " | " + kind + " | " + key
                        + "\n    " + labelA + ": " + a
                        + "\n    " + labelB + ": " + b);
            }
        }
    }

    private static Set<String> union(Set<String> first, Set<String> second) {
        Set<String> union = new LinkedHashSet<>(first);
        union.addAll(second);
        return union;
    }

    private static AnalyzerProfilesResult load(String label) {
        Path file = AnalyzerProfilesResult.fileFor(label);
        if (!Files.isRegularFile(file)) {
            return fail("No stored profiles result for label '" + label + "' at " + file.toAbsolutePath()
                    + ". Run AnalyzerProfilesParityTest with NAE_PARITY_LABEL=" + label + " first.");
        }
        return AnalyzerProfilesResult.readFrom(file);
    }

    private static String requiredEnvironmentVariable(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return fail("Environment variable " + name + " must hold the label of a stored profiles result");
        }
        return value;
    }

    private static String describe(AnalyzerProfilesResult result) {
        return result.label() + " (" + result.engine() + " " + result.serverVersion() + ")";
    }
}

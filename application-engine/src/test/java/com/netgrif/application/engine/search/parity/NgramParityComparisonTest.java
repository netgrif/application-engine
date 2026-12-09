package com.netgrif.application.engine.search.parity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.fail;

@EnabledIfEnvironmentVariable(named = "NAE_PARITY_PHASE", matches = "compare")
class NgramParityComparisonTest {

    @Test
    void storedResultsOfTwoRunsAreIdentical() {
        String labelA = requiredEnvironmentVariable("NAE_PARITY_COMPARE_A");
        String labelB = requiredEnvironmentVariable("NAE_PARITY_COMPARE_B");
        assertNotEquals(labelA, labelB, "NAE_PARITY_COMPARE_A and NAE_PARITY_COMPARE_B must name different runs");

        NgramParityResult a = load(labelA);
        NgramParityResult b = load(labelB);
        String runs = describe(a) + " vs " + describe(b);

        assertEquals(a.tokens(), b.tokens(), "analyzed tokens differ: " + runs);
        assertEquals(a.hits().keySet(), b.hits().keySet(), "queried searches differ: " + runs);
        a.hits().forEach((query, ids) -> assertEquals(ids, b.hits().get(query), "hit ids differ for query '" + query + "': " + runs));
    }

    private static NgramParityResult load(String label) {
        Path file = NgramParityResult.fileFor(label);
        if (!Files.isRegularFile(file)) {
            return fail("No stored parity result for label '" + label + "' at " + file.toAbsolutePath()
                    + ". Run NgramAnalyzerParityTest with NAE_PARITY_LABEL=" + label + " first.");
        }
        return NgramParityResult.readFrom(file);
    }

    private static String requiredEnvironmentVariable(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return fail("Environment variable " + name + " must hold the label of a stored parity result");
        }
        return value;
    }

    private static String describe(NgramParityResult result) {
        return result.label() + " (" + result.engine() + " " + result.serverVersion() + ")";
    }
}

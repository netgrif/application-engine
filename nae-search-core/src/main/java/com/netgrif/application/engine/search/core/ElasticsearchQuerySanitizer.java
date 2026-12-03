package com.netgrif.application.engine.search.core;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
public class ElasticsearchQuerySanitizer {
    public static final String[] RESERVED_CHARACTERS_TO_ESCAPE = {"\\", "+", "-", "=", "&&", "||", "!", "(", ")", "{", "}", "[", "]", "^", "\"", "~", "*", "?", ":", "/", "AND", "OR", "NOT", " "};
    public static final String[] RESERVED_CHARACTERS_TO_REMOVE = {">", "<"};
    public static final Map<String, String> RESERVED_KEYWORDS = prepareReservedKeywords();

    public static String sanitize(String query) {
        return sanitize(query, null);
    }

    public static String sanitize(String query, String[] exclude) {
        if (query == null || query.isBlank()) return query;
        Map<String, String> keywordsToEscape = excludeKeywords(exclude);
        String sanitized = StringUtils.replaceEach(query, keywordsToEscape.keySet().toArray(new String[0]), keywordsToEscape.values().toArray(new String[0]));
        log.trace("Sanitized query: {}", sanitized);
        return sanitized;
    }

    protected static Map<String, String> prepareReservedKeywords() {
        Map<String, String> result = new HashMap<>();
        for (String reservedString : RESERVED_CHARACTERS_TO_ESCAPE) {
            String escaped = Arrays.stream(reservedString.split("")).map(c -> "\\" + c).collect(Collectors.joining(""));
            result.put(reservedString, escaped);
        }
        for (String reservedString : RESERVED_CHARACTERS_TO_REMOVE) result.put(reservedString, "\\ ");
        return Collections.unmodifiableMap(result);
    }

    protected static Map<String, String> excludeKeywords(String[] exclude) {
        if (exclude == null || exclude.length == 0) return RESERVED_KEYWORDS;
        Map<String, String> keywordsToEscape = new HashMap<>(RESERVED_KEYWORDS);
        for (String toExclude : exclude) {
            if (RESERVED_KEYWORDS.containsKey(toExclude)) keywordsToEscape.remove(toExclude);
        }
        return Collections.unmodifiableMap(keywordsToEscape);
    }
}

package com.netgrif.application.engine.search;

public final class SearchEngineValidator {

    private static final String OPENSEARCH_DISTRIBUTION = "opensearch";

    private SearchEngineValidator() {
    }

    public static void validateCredentials(SearchConnectionSettings settings) {
        if (new SearchConnectionSupport(settings, null).hasIncompleteCredentials()) {
            throw new IllegalStateException("The search engine opensearch requires netgrif.engine.data.elasticsearch.username and "
                    + "netgrif.engine.data.elasticsearch.password to be set together, but only one of them is set");
        }
    }

    public static void verifyServer(SearchEngineOperations operations, SearchConnectionSettings settings) {
        switch (operations.type()) {
            case OPENSEARCH -> verifyOpenSearchServer(operations, settings);
            case ELASTICSEARCH -> {
            }
        }
    }

    private static void verifyOpenSearchServer(SearchEngineOperations operations, SearchConnectionSettings settings) {
        if (!settings.isVerifyServer()) {
            return;
        }
        SearchServerInfo info;
        try {
            info = operations.serverInfo();
        } catch (RuntimeException e) {
            throw new IllegalStateException("The search engine opensearch is selected but the server at " + settings.getUrl()
                    + " could not be verified: " + e.getMessage()
                    + ". Check netgrif.engine.data.elasticsearch.url and credentials, or set netgrif.engine.data.elasticsearch.verify-server=false", e);
        }
        if (!OPENSEARCH_DISTRIBUTION.equalsIgnoreCase(info.distribution())) {
            throw new IllegalStateException("The search engine opensearch is selected (netgrif.engine.data.search.engine) but the server at "
                    + settings.getUrl() + " reports distribution '" + info.distribution() + "' version " + info.version()
                    + ". Point netgrif.engine.data.elasticsearch.url to an OpenSearch server, select the matching search engine, "
                    + "or set netgrif.engine.data.elasticsearch.verify-server=false");
        }
    }

}

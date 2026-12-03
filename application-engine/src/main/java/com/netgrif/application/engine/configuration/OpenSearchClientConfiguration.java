package com.netgrif.application.engine.configuration;

import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.search.SearchEngineOperations;
import com.netgrif.application.engine.search.opensearch.OpenSearchClientFactory;
import com.netgrif.application.engine.search.opensearch.OpenSearchEngineOperations;
import org.opensearch.client.json.JsonpMapper;
import org.opensearch.client.json.jackson3.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.transport.OpenSearchTransport;
import org.opensearch.data.client.osc.OpenSearchTemplate;
import org.opensearch.data.core.OpenSearchMappingParametersCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.elasticsearch.config.ElasticsearchConfigurationSupport;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchConverter;
import org.springframework.data.elasticsearch.core.index.MappingParametersCustomizer;

@Configuration
@ConditionalOnProperty(prefix = "netgrif.engine.data.search", name = "engine", havingValue = "opensearch")
public class OpenSearchClientConfiguration extends ElasticsearchConfigurationSupport {

    private final DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties;
    private final ObjectProvider<SslBundles> sslBundles;

    public OpenSearchClientConfiguration(DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties,
                                         ObjectProvider<SslBundles> sslBundles) {
        this.elasticsearchProperties = elasticsearchProperties;
        this.sslBundles = sslBundles;
    }

    @Bean
    public JsonpMapper jsonpMapper() {
        return new JacksonJsonpMapper();
    }

    @Bean
    public OpenSearchTransport opensearchTransport(JsonpMapper jsonpMapper) {
        return new OpenSearchClientFactory(elasticsearchProperties, sslBundles.getIfAvailable()).createTransport(jsonpMapper);
    }

    @Bean
    public OpenSearchClient opensearchClient(OpenSearchTransport transport) {
        return new OpenSearchClient(transport);
    }

    @Bean
    public MappingParametersCustomizer opensearchMappingParametersCustomizer() {
        return new OpenSearchMappingParametersCustomizer();
    }

    @Bean(name = {"elasticsearchOperations", "elasticsearchTemplate", "opensearchOperations", "opensearchTemplate"})
    @Primary
    public ElasticsearchOperations opensearchOperations(ElasticsearchConverter elasticsearchConverter,
                                                        OpenSearchClient opensearchClient,
                                                        MappingParametersCustomizer opensearchMappingParametersCustomizer) {
        OpenSearchTemplate template = new OpenSearchTemplate(opensearchClient, elasticsearchConverter, opensearchMappingParametersCustomizer);
        template.setRefreshPolicy(refreshPolicy());
        return template;
    }

    @Bean
    public SearchEngineOperations searchEngineOperations(OpenSearchClient opensearchClient, ElasticsearchOperations elasticsearchOperations) {
        return new OpenSearchEngineOperations(opensearchClient, elasticsearchOperations);
    }
}

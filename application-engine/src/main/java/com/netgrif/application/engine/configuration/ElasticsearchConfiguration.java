package com.netgrif.application.engine.configuration;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.search.SearchEngineOperations;
import com.netgrif.application.engine.search.elasticsearch.ElasticsearchClientConfigurationFactory;
import com.netgrif.application.engine.search.elasticsearch.ElasticsearchEngineOperations;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.*;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchConverter;

@Configuration
@ConditionalOnProperty(prefix = "netgrif.engine.data.search", name = "engine", havingValue = "elasticsearch", matchIfMissing = true)
public class ElasticsearchConfiguration extends org.springframework.data.elasticsearch.client.elc.ElasticsearchConfiguration {

    private final DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties;
    private final ObjectProvider<SslBundles> sslBundles;

    public ElasticsearchConfiguration(DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties,
                                      ObjectProvider<SslBundles> sslBundles) {
        this.elasticsearchProperties = elasticsearchProperties;
        this.sslBundles = sslBundles;
    }

    @NotNull
    @Override
    public ClientConfiguration clientConfiguration() {
        return new ElasticsearchClientConfigurationFactory(elasticsearchProperties, sslBundles.getIfAvailable()).create();
    }

    @Bean(name = {"elasticsearchOperations", "elasticsearchTemplate"})
    @Primary
    @Override
    public ElasticsearchOperations elasticsearchOperations(ElasticsearchConverter elasticsearchConverter,
                                                           ElasticsearchClient elasticsearchClient) {
        return super.elasticsearchOperations(elasticsearchConverter, elasticsearchClient);
    }

    @Bean
    public SearchEngineOperations searchEngineOperations(ElasticsearchClient elasticsearchClient,
                                                         Rest5Client elasticsearchRest5Client,
                                                         ElasticsearchOperations elasticsearchOperations) {
        return new ElasticsearchEngineOperations(elasticsearchClient, elasticsearchRest5Client, elasticsearchOperations);
    }
}

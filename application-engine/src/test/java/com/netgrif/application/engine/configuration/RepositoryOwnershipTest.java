package com.netgrif.application.engine.configuration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ConfigurationClassPostProcessor;
import org.springframework.data.elasticsearch.repository.support.ElasticsearchRepositoryFactoryBean;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RepositoryOwnershipTest {

    private static final List<String> ELASTIC_REPOSITORY_BEANS = List.of(
            "elasticCaseRepository",
            "elasticTaskRepository",
            "elasticPetriNetRepository");

    @Test
    void elasticsearchRepositoriesAreNotClaimedByMongoWhenMongoIsRegisteredLast() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.setAllowBeanDefinitionOverriding(true);
            context.register(SearchConfiguration.class, MongoConfigurationUnderTest.class);

            ConfigurationClassPostProcessor postProcessor = new ConfigurationClassPostProcessor();
            postProcessor.setEnvironment(context.getEnvironment());
            postProcessor.setResourceLoader(context);
            postProcessor.setBeanClassLoader(context.getClassLoader());
            postProcessor.postProcessBeanDefinitionRegistry(context);

            for (String beanName : ELASTIC_REPOSITORY_BEANS) {
                BeanDefinition definition = context.getBeanDefinition(beanName);
                assertEquals(ElasticsearchRepositoryFactoryBean.class.getName(), definition.getBeanClassName(), beanName);
            }
        }
    }

    static class MongoConfigurationUnderTest extends MongoClientConfiguration {

        MongoConfigurationUnderTest() {
            super(null);
        }
    }
}

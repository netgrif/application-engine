package com.netgrif.application.engine.configuration.quartz;

import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.PropertiesFactoryBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.scheduling.quartz.SchedulerFactoryBean;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

@Slf4j
@Configuration
public class QuartzConfiguration {

    public static final String REINDEX_SCHEDULER = "reindexScheduler";

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private AutowiringSpringBeanJobFactory jobFactory;

    @Autowired
    private DataConfigurationProperties.MongoProperties mongoProperties;

    @Bean
    public Properties quartzProperties() throws IOException {
        PropertiesFactoryBean propertiesFactoryBean = new PropertiesFactoryBean();
        propertiesFactoryBean.setLocation(new ClassPathResource("quartz.properties"));
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        List<Resource> resourceList = new ArrayList<>();
        try {
            Resource[] resourcesClassApp = resolver.getResources("classpath*:/application.yaml");
            Resource[] resourcesClass = resolver.getResources("classpath*:/quartz.properties");
            Resource[] resources = resolver.getResources("file:/*/quartz.properties");
            Collections.addAll(resourceList, resourcesClassApp);
            Collections.addAll(resourceList, resourcesClass);
            Collections.addAll(resourceList, resources);
        } catch (Exception e) {
            log.error("", e);
        }
        propertiesFactoryBean.setLocations(resourceList.toArray(new Resource[]{}));
        propertiesFactoryBean.afterPropertiesSet();
        return propertiesFactoryBean.getObject();
    }

    // TODO 2025-04-23 z nejakého dôvodu aj SchedulerFactory je registrovaná ako scheduler beana a tak táto bean je ako duplicita
//    @Bean
//    public Scheduler scheduler() throws Exception {
//        return schedulerFactoryBean().getScheduler();
//    }


    @Bean
    @Primary
    public SchedulerFactoryBean schedulerFactoryBean() throws Exception {
        return createSchedulerFactory(mongoJobStoreProperties(), "netgrif_quartz");
    }

    /**
     * Dedicated scheduler for the scheduled Elasticsearch reindex. It has its own scheduler name, its own collections
     * (jobs and triggers are not filtered by scheduler name in the Mongo job store) and its own worker thread, so a long
     * running reindex cannot delay time triggers of the primary scheduler.
     */
    @Bean(name = REINDEX_SCHEDULER)
    @ConditionalOnExpression("'${netgrif.engine.data.elasticsearch.reindex}'!= 'null'")
    public SchedulerFactoryBean reindexSchedulerFactoryBean() throws Exception {
        Properties properties = mongoJobStoreProperties();
        properties.setProperty("org.quartz.scheduler.instanceName", "netgrif_reindex");
        properties.setProperty("org.quartz.jobStore.collectionPrefix", "netgrif_quartz_reindex");
        return createSchedulerFactory(properties, "netgrif_quartz_reindex");
    }

    private Properties mongoJobStoreProperties() throws IOException {
        Properties properties = new Properties();
        properties.putAll(quartzProperties());
        if (mongoProperties.getHost() != null && !mongoProperties.getHost().equals("null")) {
            properties.setProperty("org.quartz.jobStore.mongoUri", "mongodb://" + mongoProperties.getHost() + ":27017/");
        } else if (mongoProperties.getUri() != null && !mongoProperties.getUri().equals("null")) {
            properties.setProperty("org.quartz.jobStore.mongoUri", mongoProperties.getUri());
        }
        properties.setProperty("org.quartz.jobStore.dbName", mongoProperties.getDatabase());
        properties.setProperty("org.quartz.jobStore.class", "com.netgrif.quartz.mongodb.MongoDBJobStore");
        properties.setProperty("spring.quartz.properties.org.quartz.jobStore.isClustered", "false");
        properties.setProperty("org.quartz.jobStore.isClustered", "true");
        properties.setProperty("org.quartz.threadPool.threadCount", "1");
        properties.setProperty("org.quartz.scheduler.instanceName", "netgrif_onloadcode");
        properties.setProperty("org.quartz.jobStore.checkInErrorHandler", "com.netgrif.quartz.mongodb.cluster.NoOpErrorHandler");
        properties.setProperty("org.quartz.jobStore.jobDataAsBase64", "false");
        return properties;
    }

    private SchedulerFactoryBean createSchedulerFactory(Properties properties, String schedulerName) {
        SchedulerFactoryBean schedulerFactory = new SchedulerFactoryBean();
        schedulerFactory.setApplicationContext(applicationContext);
        schedulerFactory.setAutoStartup(false);
        schedulerFactory.setApplicationContextSchedulerContextKey("applicationContext");
        schedulerFactory.setQuartzProperties(properties);
        jobFactory.setApplicationContext(applicationContext);
        schedulerFactory.setJobFactory(jobFactory);
        schedulerFactory.setOverwriteExistingJobs(true);
        schedulerFactory.setSchedulerName(schedulerName);
        return schedulerFactory;
    }

}

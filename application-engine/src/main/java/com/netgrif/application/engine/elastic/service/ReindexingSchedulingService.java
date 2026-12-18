package com.netgrif.application.engine.elastic.service;

import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.configuration.quartz.QuartzConfiguration;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticIndexService;
import com.netgrif.application.engine.elastic.service.scheduler.ReindexJob;
import com.netgrif.application.engine.startup.ApplicationEngineStartupRunner;
import com.netgrif.application.engine.startup.annotation.RunnerOrder;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.ObjectAlreadyExistsException;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.Objects;

/**
 * Plans and runs the scheduled reindex of stale cases and tasks.
 * <p>
 * The reindex is a Quartz job persisted in MongoDB and executed by a dedicated clustered scheduler
 * (see {@link QuartzConfiguration#REINDEX_SCHEDULER}), so in a multi replica deployment every scheduled run is executed
 * by exactly one replica. The next run is planned as a one-shot trigger at the start of every execution. On startup
 * every replica removes expired triggers (and triggers planned from a different cron expression) and plans a new one
 * if no valid trigger remains in the database.
 * <p>
 * The point in time of the last successful run is stored in the job data, so it is shared by all replicas. The actual
 * indexing is delegated to {@link IElasticIndexService#bulkIndex(boolean, LocalDateTime, Integer, Integer)}; this class
 * only decides <em>when</em> and <em>from which point in time</em> it runs.
 * <p>
 * The cron expression is taken from {@code netgrif.engine.data.elasticsearch.reindex} and uses the Spring cron syntax.
 * The service is not created when the property is not set.
 */
@Component
@RunnerOrder(191)
@ConditionalOnExpression("'${netgrif.engine.data.elasticsearch.reindex}'!= 'null'")
public class ReindexingSchedulingService implements ApplicationEngineStartupRunner {

    private static final Logger log = LoggerFactory.getLogger(ReindexingSchedulingService.class);

    private static final JobKey JOB_KEY = new JobKey("reindex", "reindex");
    private static final String TRIGGER_GROUP = "reindex";
    private static final String CRON_KEY = "cron";
    private static final String LAST_RUN_KEY = "lastRun";
    private static final Duration EXPIRY_GRACE = Duration.ofMinutes(1);

    private final IElasticIndexService elasticIndexService;
    private final Scheduler scheduler;
    private final String cron;
    private final CronExpression cronExpression;
    private final Duration reindexFrom;

    @Value("${netgrif.engine.quartz.scheduler.run:true}")
    private boolean startScheduler;

    /**
     * @param elasticsearchProperties source of the cron expression ({@code reindex}) and of the initial look-back
     *                                window ({@code reindex-from})
     * @param elasticIndexService     service that performs the reindex itself
     * @param scheduler               the dedicated reindex scheduler
     * @throws IllegalArgumentException when the cron expression is invalid or {@code reindex-from} is negative
     */
    @Autowired
    public ReindexingSchedulingService(
            DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties,
            IElasticIndexService elasticIndexService,
            @Qualifier(QuartzConfiguration.REINDEX_SCHEDULER)
            Scheduler scheduler) {
        this.elasticIndexService = elasticIndexService;
        this.scheduler = scheduler;

        this.reindexFrom = elasticsearchProperties.getReindexFrom();
        if (reindexFrom != null && reindexFrom.isNegative()) {
            throw new IllegalArgumentException("netgrif.engine.data.elasticsearch.reindex-from must be non-negative");
        }
        this.cron = elasticsearchProperties.getReindex();
        this.cronExpression = CronExpression.parse(cron);
    }

    /**
     * Makes sure that the reindex job and exactly one valid trigger exist in the database, then starts the scheduler.
     * The triggers are checked before the scheduler starts, so the expired ones are never fired by misfire handling.
     */
    @Override
    public void run(ApplicationArguments args) throws Exception {
        reconcile();
        if (startScheduler) {
            log.info("Starting reindex Quartz scheduler");
            scheduler.start();
        }
    }

    /**
     * Creates the reindex job if it does not exist, removes triggers that are expired or were planned from a different
     * cron expression and plans a new trigger when there is no valid one. Safe to call from several replicas at once.
     */
    public void reconcile() {
        try {
            if (!scheduler.checkExists(JOB_KEY)) {
                try {
                    scheduler.addJob(buildJobDetail(), false);
                } catch (ObjectAlreadyExistsException e) {
                    log.debug("Reindex job was created by another replica");
                }
            }

            Date expiredBefore = Date.from(Instant.now().minus(EXPIRY_GRACE));
            boolean hasValidTrigger = false;
            for (Trigger trigger : scheduler.getTriggersOfJob(JOB_KEY)) {
                if (isStale(trigger, expiredBefore)) {
                    log.info("Removing stale reindex trigger [{}] (next fire time {})", trigger.getKey(), trigger.getNextFireTime());
                    scheduler.unscheduleJob(trigger.getKey());
                } else {
                    hasValidTrigger = true;
                }
            }
            if (!hasValidTrigger) {
                scheduleNext();
            }
        } catch (SchedulerException e) {
            log.error("Failed to reconcile the scheduled reindex, it will not be planned until the next restart", e);
        }
    }

    /**
     * Runs one scheduled reindex. Called by {@link ReindexJob} when the scheduled trigger fires.
     * <p>
     * The next run is planned first, so a failure of this run cannot break the chain of scheduled runs. The point in
     * time of the last run is advanced only after the reindex succeeded, so a failed run is covered by the next one.
     *
     * @param context the execution context of the reindex job; its job data holds the last successful run
     */
    public void executeScheduled(JobExecutionContext context) {
        try {
            scheduleNext();
        } catch (SchedulerException e) {
            log.error("Failed to plan the next scheduled reindex", e);
        }

        JobDataMap jobData = context.getJobDetail().getJobDataMap();
        LocalDateTime startedAt = LocalDateTime.now();
        LocalDateTime lastRun = jobData.containsKey(LAST_RUN_KEY)
                ? toLocalDateTime(jobData.getLong(LAST_RUN_KEY))
                : initialLastRun();

        log.info("Reindexing stale cases: started reindexing after {}", lastRun);
        elasticIndexService.bulkIndex(false, lastRun, null, null);
        jobData.put(LAST_RUN_KEY, toEpochMillis(startedAt));
        log.info("Reindexing stale cases: end");
    }

    private void scheduleNext() throws SchedulerException {
        long fireAt = Objects.requireNonNull(cronExpression.next(ZonedDateTime.now(ZoneId.systemDefault()))).toInstant().toEpochMilli();
        Trigger trigger = TriggerBuilder.newTrigger()
                .withIdentity(new TriggerKey("reindex-" + fireAt, TRIGGER_GROUP))
                .forJob(JOB_KEY)
                .usingJobData(CRON_KEY, cron)
                .startAt(new Date(fireAt))
                .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                        .withRepeatCount(0)
                        .withMisfireHandlingInstructionFireNow())
                .build();
        try {
            scheduler.scheduleJob(trigger);
            log.info("Scheduled reindex planned for {}", trigger.getStartTime());
        } catch (ObjectAlreadyExistsException e) {
            log.debug("Scheduled reindex for {} is already planned", trigger.getStartTime());
        }
    }

    private boolean isStale(Trigger trigger, Date expiredBefore) {
        return trigger.getNextFireTime() == null
                || trigger.getNextFireTime().before(expiredBefore)
                || !cron.equals(trigger.getJobDataMap().getString(CRON_KEY));
    }

    private JobDetail buildJobDetail() {
        return JobBuilder.newJob(ReindexJob.class)
                .withIdentity(JOB_KEY)
                .storeDurably(true)
                .requestRecovery(false)
                .usingJobData(LAST_RUN_KEY, toEpochMillis(initialLastRun()))
                .build();
    }

    private LocalDateTime initialLastRun() {
        LocalDateTime now = LocalDateTime.now();
        return reindexFrom == null ? now : now.minus(reindexFrom);
    }

    private long toEpochMillis(LocalDateTime dateTime) {
        return dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private LocalDateTime toLocalDateTime(long epochMillis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault());
    }
}

package com.netgrif.application.engine.elastic.service;

import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticIndexService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.ObjectAlreadyExistsException;
import org.quartz.Scheduler;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReindexingSchedulingServiceTest {

    private static final String CRON = "0 0 * * * *";
    private static final JobKey JOB_KEY = new JobKey("reindex", "reindex");

    @Mock
    private IElasticIndexService elasticIndexService;

    @Mock
    private Scheduler scheduler;

    @Test
    void rejectsNegativeReindexWindow() {
        DataConfigurationProperties.ElasticsearchProperties properties = properties(Duration.ofSeconds(-1));

        assertThrows(IllegalArgumentException.class, () -> task(properties));
    }

    @Test
    void rejectsInvalidCronExpression() {
        DataConfigurationProperties.ElasticsearchProperties properties = properties(null);
        properties.setReindex("not a cron");

        assertThrows(IllegalArgumentException.class, () -> task(properties));
    }

    @Test
    void reconcileCreatesJobAndPlansTriggerWhenNothingIsStored() throws Exception {
        ReindexingSchedulingService task = task(properties(Duration.ofHours(1)));
        when(scheduler.checkExists(JOB_KEY)).thenReturn(false);
        when(scheduler.getTriggersOfJob(JOB_KEY)).thenReturn(List.of());

        task.reconcile();

        ArgumentCaptor<JobDetail> jobCaptor = ArgumentCaptor.forClass(JobDetail.class);
        verify(scheduler).addJob(jobCaptor.capture(), eq(false));
        assertEquals(JOB_KEY, jobCaptor.getValue().getKey());
        assertTrue(jobCaptor.getValue().isDurable());
        assertTrue(jobCaptor.getValue().getJobDataMap().containsKey("lastRun"));

        ArgumentCaptor<Trigger> triggerCaptor = ArgumentCaptor.forClass(Trigger.class);
        verify(scheduler).scheduleJob(triggerCaptor.capture());
        Trigger trigger = triggerCaptor.getValue();
        assertInstanceOf(SimpleTrigger.class, trigger);
        assertEquals(JOB_KEY, trigger.getJobKey());
        assertTrue(trigger.getKey().getName().startsWith("reindex-"));
        assertEquals(CRON, trigger.getJobDataMap().getString("cron"));
        assertTrue(trigger.getStartTime().after(new Date()));
    }

    @Test
    void reconcileStartsLastRunAtConfiguredReindexWindow() throws Exception {
        ReindexingSchedulingService task = task(properties(Duration.ofHours(1)));
        when(scheduler.checkExists(JOB_KEY)).thenReturn(false);

        LocalDateTime before = LocalDateTime.now().minusHours(1);
        task.reconcile();
        LocalDateTime after = LocalDateTime.now().minusHours(1);

        ArgumentCaptor<JobDetail> jobCaptor = ArgumentCaptor.forClass(JobDetail.class);
        verify(scheduler).addJob(jobCaptor.capture(), eq(false));
        long lastRun = jobCaptor.getValue().getJobDataMap().getLong("lastRun");
        assertFalse(toLocalDateTime(lastRun).isBefore(before.minusSeconds(1)));
        assertFalse(toLocalDateTime(lastRun).isAfter(after.plusSeconds(1)));
    }

    @Test
    void reconcileKeepsValidTrigger() throws Exception {
        ReindexingSchedulingService task = task(properties(null));
        Trigger valid = mock(Trigger.class);
        when(valid.getNextFireTime()).thenReturn(new Date(System.currentTimeMillis() + 600_000));
        when(valid.getJobDataMap()).thenReturn(cronData(CRON));
        when(scheduler.checkExists(JOB_KEY)).thenReturn(true);
        doReturn(List.of(valid)).when(scheduler).getTriggersOfJob(JOB_KEY);

        task.reconcile();

        verify(scheduler, never()).addJob(any(JobDetail.class), anyBoolean());
        verify(scheduler, never()).unscheduleJob(any(TriggerKey.class));
        verify(scheduler, never()).scheduleJob(any(Trigger.class));
    }

    @Test
    void reconcileRemovesExpiredTriggerAndPlansNewOne() throws Exception {
        ReindexingSchedulingService task = task(properties(null));
        TriggerKey expiredKey = new TriggerKey("reindex-1", "reindex");
        Trigger expired = mock(Trigger.class);
        when(expired.getKey()).thenReturn(expiredKey);
        when(expired.getNextFireTime()).thenReturn(new Date(System.currentTimeMillis() - 3_600_000));
        when(scheduler.checkExists(JOB_KEY)).thenReturn(true);
        doReturn(List.of(expired)).when(scheduler).getTriggersOfJob(JOB_KEY);

        task.reconcile();

        InOrder order = inOrder(scheduler);
        order.verify(scheduler).unscheduleJob(expiredKey);
        order.verify(scheduler).scheduleJob(any(Trigger.class));
    }

    @Test
    void reconcileRemovesTriggerWithoutNextFireTime() throws Exception {
        ReindexingSchedulingService task = task(properties(null));
        TriggerKey staleKey = new TriggerKey("reindex-2", "reindex");
        Trigger stale = mock(Trigger.class);
        when(stale.getKey()).thenReturn(staleKey);
        when(stale.getNextFireTime()).thenReturn(null);
        when(scheduler.checkExists(JOB_KEY)).thenReturn(true);
        doReturn(List.of(stale)).when(scheduler).getTriggersOfJob(JOB_KEY);

        task.reconcile();

        verify(scheduler).unscheduleJob(staleKey);
        verify(scheduler).scheduleJob(any(Trigger.class));
    }

    @Test
    void reconcileReplacesTriggerPlannedFromDifferentCron() throws Exception {
        ReindexingSchedulingService task = task(properties(null));
        TriggerKey oldKey = new TriggerKey("reindex-3", "reindex");
        Trigger old = mock(Trigger.class);
        when(old.getKey()).thenReturn(oldKey);
        when(old.getNextFireTime()).thenReturn(new Date(System.currentTimeMillis() + 600_000));
        when(old.getJobDataMap()).thenReturn(cronData("0 */10 * * * *"));
        when(scheduler.checkExists(JOB_KEY)).thenReturn(true);
        doReturn(List.of(old)).when(scheduler).getTriggersOfJob(JOB_KEY);

        task.reconcile();

        verify(scheduler).unscheduleJob(oldKey);
        verify(scheduler).scheduleJob(any(Trigger.class));
    }

    @Test
    void reconcileToleratesTriggerPlannedByAnotherReplica() throws Exception {
        ReindexingSchedulingService task = task(properties(null));
        when(scheduler.checkExists(JOB_KEY)).thenReturn(true);
        when(scheduler.getTriggersOfJob(JOB_KEY)).thenReturn(List.of());
        doThrow(new ObjectAlreadyExistsException("exists")).when(scheduler).scheduleJob(any(Trigger.class));

        assertDoesNotThrow(task::reconcile);
    }

    @Test
    void runReconcilesBeforeStartingSchedulerWhenEnabled() throws Exception {
        ReindexingSchedulingService task = task(properties(null));
        ReflectionTestUtils.setField(task, "startScheduler", true);

        task.run(new DefaultApplicationArguments());

        InOrder order = inOrder(scheduler);
        order.verify(scheduler).scheduleJob(any(Trigger.class));
        order.verify(scheduler).start();
    }

    @Test
    void runOnlyReconcilesWhenSchedulerStartIsDisabled() throws Exception {
        ReindexingSchedulingService task = task(properties(null));
        ReflectionTestUtils.setField(task, "startScheduler", false);

        task.run(new DefaultApplicationArguments());

        verify(scheduler).scheduleJob(any(Trigger.class));
        verify(scheduler, never()).start();
    }

    @Test
    void executeScheduledPlansNextRunBeforeReindexingFromStoredLastRun() throws Exception {
        ReindexingSchedulingService task = task(properties(null));
        long storedLastRun = System.currentTimeMillis() - 3_600_000;
        JobDataMap jobData = new JobDataMap();
        jobData.put("lastRun", storedLastRun);
        JobExecutionContext context = context(jobData);

        task.executeScheduled(context);

        InOrder order = inOrder(scheduler, elasticIndexService);
        order.verify(scheduler).scheduleJob(any(Trigger.class));
        order.verify(elasticIndexService).bulkIndex(eq(false), eq(toLocalDateTime(storedLastRun)), isNull(), isNull());
        assertTrue(jobData.getLong("lastRun") > storedLastRun);
    }

    @Test
    void executeScheduledFallsBackToReindexWindowWhenNoLastRunIsStored() throws Exception {
        ReindexingSchedulingService task = task(properties(Duration.ofHours(1)));
        JobExecutionContext context = context(new JobDataMap());

        LocalDateTime before = LocalDateTime.now().minusHours(1);
        task.executeScheduled(context);

        ArgumentCaptor<LocalDateTime> captor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(elasticIndexService).bulkIndex(eq(false), captor.capture(), isNull(), isNull());
        assertFalse(captor.getValue().isBefore(before.minusSeconds(1)));
        assertFalse(captor.getValue().isAfter(LocalDateTime.now().minusHours(1).plusSeconds(1)));
    }

    @Test
    void executeScheduledKeepsLastRunWhenReindexFails() {
        ReindexingSchedulingService task = task(properties(null));
        long storedLastRun = System.currentTimeMillis() - 3_600_000;
        JobDataMap jobData = new JobDataMap();
        jobData.put("lastRun", storedLastRun);
        JobExecutionContext context = context(jobData);
        doThrow(new IllegalStateException("elastic down")).when(elasticIndexService).bulkIndex(anyBoolean(), any(), any(), any());

        assertThrows(IllegalStateException.class, () -> task.executeScheduled(context));

        assertEquals(storedLastRun, jobData.getLong("lastRun"));
    }

    private JobExecutionContext context(JobDataMap jobData) {
        JobDetail jobDetail = mock(JobDetail.class);
        when(jobDetail.getJobDataMap()).thenReturn(jobData);
        JobExecutionContext context = mock(JobExecutionContext.class);
        when(context.getJobDetail()).thenReturn(jobDetail);
        return context;
    }

    private JobDataMap cronData(String cron) {
        JobDataMap data = new JobDataMap();
        data.put("cron", cron);
        return data;
    }

    private LocalDateTime toLocalDateTime(long epochMillis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault());
    }

    private ReindexingSchedulingService task(DataConfigurationProperties.ElasticsearchProperties properties) {
        return new ReindexingSchedulingService(properties, elasticIndexService, scheduler);
    }

    private DataConfigurationProperties.ElasticsearchProperties properties(Duration reindexFrom) {
        DataConfigurationProperties.ElasticsearchProperties properties = new DataConfigurationProperties.ElasticsearchProperties();
        properties.setReindexFrom(reindexFrom);
        properties.setReindex(CRON);
        return properties;
    }
}

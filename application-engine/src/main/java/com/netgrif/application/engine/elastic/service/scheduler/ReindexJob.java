package com.netgrif.application.engine.elastic.service.scheduler;

import com.netgrif.application.engine.elastic.service.ReindexingSchedulingService;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.PersistJobDataAfterExecution;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Quartz job of the scheduled reindex. It is instantiated and autowired by Quartz on every execution.
 */
@DisallowConcurrentExecution
@PersistJobDataAfterExecution
public class ReindexJob implements Job {

    @Autowired
    private ReindexingSchedulingService reindexingSchedulingService;

    @Override
    public void execute(JobExecutionContext context) {
        reindexingSchedulingService.executeScheduled(context);
    }
}

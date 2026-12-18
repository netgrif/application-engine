package com.netgrif.application.engine.elastic.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.elastic.domain.BulkOperationWrapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;


/**
 * Write-behind buffer for the Elasticsearch operations produced while the application runs.
 * <p>
 * Callers (currently {@link ElasticCaseService}) {@linkplain #push(BulkOperationWrapper) push} single operations
 * (index, partial update, delete) and return immediately. The manager collects them in a bounded in-memory queue and a
 * background thread sends them to Elasticsearch in batches with the bulk API, so a burst of case modifications results
 * in a few bulk requests instead of one request per case. After a batch was accepted by Elasticsearch, the events
 * attached to its operations (for example {@code IndexCaseEvent}) are published.
 * <p>
 * This class is responsible for:
 * <ul>
 *     <li>enqueuing bulk operations in a bounded queue; {@link #push} blocks while the queue is full, which slows the
 *     producers down instead of exhausting memory,</li>
 *     <li>flushing the queue: an operation waits for at most the configured delay, and a full batch is flushed
 *     immediately without waiting for it,</li>
 *     <li>flushing everything that is left when the application shuts down ({@link #shutdown()}).</li>
 * </ul>
 * <b>Flush scheduling.</b> The invariant of the class is that a non-empty queue always has a flush scheduled. The
 * first operation that arrives starts a timer of {@code delay}; operations that arrive meanwhile join the same batch and
 * do <em>not</em> restart the timer, so the time an operation waits is bounded by {@code delay} even under a steady
 * stream of operations. When a full batch ({@code max-batch-size}) is waiting, the flush is scheduled to run
 * immediately. The flush runs on the scheduler thread, never on the thread that pushes. A flush sends full batches one
 * after another; whatever is left afterwards, including the rest of the queue after a failed batch, is flushed after
 * the next {@code delay}.
 * <p>
 * <b>Delivery guarantees.</b> The queue lives in memory and is not shared between application instances. When a bulk
 * request fails, the batch is logged and dropped; it is <em>not</em> put back into the queue and the events of its
 * operations are not published. The rest of the queue is not affected and is sent after the next delay. Elasticsearch is
 * then repaired by a reindex - the scheduled one (see {@link ReindexingSchedulingService}) or the manual
 * {@code /reindex} endpoints - which rebuilds the documents from MongoDB. Operations that are still in the queue when
 * the JVM is killed are lost in the same way.
 * <p>
 * <b>Difference from {@link ElasticIndexService}.</b> This class buffers and sends <em>individual operations that
 * somebody else has already prepared</em>, asynchronously and in the background. It does not read from MongoDB, does
 * not touch indices and does not know about cases or tasks. {@link ElasticIndexService} administers indices and
 * performs the mass reindex synchronously on the calling thread. Tasks use a different mechanism,
 * {@link ElasticTaskQueueManager}, which serializes operations per task instead of batching them.
 * <p>
 * Every instance owns its own queue, its own timer and a scheduled thread pool of
 * {@code netgrif.engine.data.elasticsearch.queue.scheduled-executor-pool-size} threads, so it must be shut down
 * explicitly. {@link ElasticCaseService} keeps one instance for indexing and one for deletion.
 * <p>
 * Key components of this class:
 * <ul>
 *     <li>{@code queue}: a thread-safe bounded queue that holds the bulk operations before processing,</li>
 *     <li>{@code scheduler}: a scheduled executor service that runs the flushes,</li>
 *     <li>{@code atomicDelayer}: the flush that is currently scheduled, if any; guarded by {@code timerLock},</li>
 *     <li>{@code queueProperties}: maximum queue size, batch size, flush delay and refresh policy,</li>
 *     <li>{@code elasticsearchClient}: the client used to send the bulk requests,</li>
 *     <li>{@code eventPublisher}: publishes the events of successfully flushed operations.</li>
 * </ul>
 * The class is thread-safe.
 **/
public final class ElasticQueueManager {

    private final Logger log = LoggerFactory.getLogger(ElasticQueueManager.class);

    private final BlockingQueue<BulkOperationWrapper> queue;

    private final ScheduledExecutorService scheduler;

    private final AtomicReference<ScheduledFuture<?>> atomicDelayer;

    /**
     * Guards the decision whether a flush has to be scheduled. It is separate from the monitor of {@link #flush()} on
     * purpose: pushing must not wait for a bulk request that is in flight.
     */
    private final Object timerLock = new Object();

    private final DataConfigurationProperties.ElasticsearchProperties.QueueProperties queueProperties;

    private final ElasticsearchClient elasticsearchClient;

    private final ApplicationEventPublisher eventPublisher;

    /**
     * Constructs an ElasticQueueManager instance.
     *
     * @param elasticsearchProperties the configuration properties for Elasticsearch, including queue parameters
     *                                such as maximum queue size, batch size, and flush delay.
     * @param elasticsearchClient     the Elasticsearch client used to perform bulk operations.
     * @param eventPublisher          an event publisher for broadcasting events related to processed operations.
     */
    public ElasticQueueManager(DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties,
                               ElasticsearchClient elasticsearchClient,
                               ApplicationEventPublisher eventPublisher) {
        atomicDelayer = new AtomicReference<>();
        queueProperties = elasticsearchProperties.getQueue();
        queue = new LinkedBlockingDeque<>(queueProperties.getMaxQueueSize());
        scheduler = Executors.newScheduledThreadPool(queueProperties.getScheduledExecutorPoolSize());
        this.elasticsearchClient = elasticsearchClient;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Shuts down the ElasticQueueManager gracefully.
     * <p>
     * This method cancels any pending scheduled tasks, flushes all remaining elements in the queue
     * to Elasticsearch, and shuts down the executor service. It ensures that no queued operations
     * are lost during the application shutdown process.
     **/
    @PreDestroy
    public void shutdown() {
        ScheduledFuture<?> delayer;
        synchronized (timerLock) {
            delayer = atomicDelayer.getAndSet(null);
        }
        if (delayer != null) {
            delayer.cancel(false);
        }
        scheduler.shutdown();
        while (!queue.isEmpty()) {
            flush();
        }
        try {
            if (!scheduler.awaitTermination(30, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
        }
    }


    /**
     * Adds a bulk operation to the queue and makes sure that it is going to be flushed.
     * <p>
     * If the queue holds a full batch, the flush is scheduled to run immediately. Otherwise the operation is flushed
     * at the latest after the configured delay; a flush that is already scheduled is kept, so a steady stream of
     * operations cannot postpone it. The flush always runs on the scheduler thread, this method never sends anything
     * and does not wait for a bulk request that is already running.
     * <p>
     * When the queue is full, the call blocks until there is space. If the waiting thread is interrupted, the
     * operation is <b>not</b> queued; the error is logged and the interrupt flag of the thread is restored.
     * An operation pushed after {@link #shutdown()} is queued but never sent.
     *
     * @param operation the bulk operation to be added to the queue.
     */
    public void push(BulkOperationWrapper operation) {
        try {
            queue.put(operation);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Interrupted while pushing to operation queue, the operation was not queued", e);
            return;
        }
        scheduleFlush(queue.size() >= queueProperties.getMaxBatchSize());
    }

    /**
     * Sends the contents of the queue to Elasticsearch, batch by batch, on the calling thread.
     * <p>
     * Batches of up to the configured maximum size are taken from the queue and sent with the bulk API as long as a
     * full batch is waiting. A partial batch is sent too, but then the method stops and the rest, if any, is
     * left for a flush that is scheduled after the configured delay. When a bulk request fails, the batch is dropped
     * (it will be repaired by a reindex), the method stops and the remaining operations are flushed after the delay,
     * so a failing Elasticsearch is not hit by a tight loop of failing requests. Events of the operations of a batch
     * are published after the batch was accepted, in the order of the batches.
     * <p>
     * This method is thread-safe and ensures that only one flush operation executes at any time. Every call removes at
     * least one batch from a non-empty queue.
     */
    private synchronized void flush() {
        synchronized (timerLock) {
            atomicDelayer.set(null);
        }

        while (!queue.isEmpty()) {
            List<BulkOperationWrapper> batch = pollBatch();
            String uuid = UUID.randomUUID().toString();
            if (!send(batch, uuid)) {
                break;
            }
            publishEventsOfBatch(batch, uuid);
            if (queue.size() < queueProperties.getMaxBatchSize()) {
                break;
            }
        }

        if (!queue.isEmpty()) {
            scheduleFlush(false);
        }
    }

    /**
     * Removes up to the configured maximum number of operations from the queue.
     *
     * @return the removed operations, in the order they were pushed
     */
    private List<BulkOperationWrapper> pollBatch() {
        List<BulkOperationWrapper> batch = new ArrayList<>();
        while (!queue.isEmpty() && batch.size() < queueProperties.getMaxBatchSize()) {
            BulkOperationWrapper operation = queue.poll();
            if (operation != null) {
                batch.add(operation);
            }
        }
        return batch;
    }

    /**
     * Sends the batch to Elasticsearch. A failure is logged; the batch is not retried.
     *
     * @param batch the operations to send
     * @param uuid  identifier of the batch used in log messages
     * @return {@code true} if the request was accepted by Elasticsearch, {@code false} if it failed
     */
    private boolean send(List<BulkOperationWrapper> batch, String uuid) {
        try {
            log.debug("Index started with batch size: {} and id: {}", batch.size(), uuid);
            elasticsearchClient.bulk(new BulkRequest.Builder().operations(batch.stream().map(BulkOperationWrapper::getOperation).toList()).refresh(queueProperties.getRefreshPolicy()).build());
            log.debug("Index finished with batch size: {} and id: {}", batch.size(), uuid);
            return true;
        } catch (Exception e) {
            log.error("Bulk operation failed for batch id: {} with {} operations. " +
                            "Operations will be retried via scheduled indexing or manual reindex.",
                    uuid, batch.size(), e);
            return false;
        }
    }

    /**
     * Makes sure that a flush is scheduled for the operations in the queue.
     * <p>
     * A flush that is already pending is kept (the timer is not restarted), except that a flush with a delay is
     * replaced by an immediate one when a full batch is waiting. Does nothing after {@link #shutdown()}.
     *
     * @param immediate {@code true} to flush without waiting for the configured delay
     */
    private void scheduleFlush(boolean immediate) {
        synchronized (timerLock) {
            if (scheduler.isShutdown()) {
                return;
            }
            ScheduledFuture<?> pending = atomicDelayer.get();
            if (pending != null && !pending.isDone() && (!immediate || pending.getDelay(TimeUnit.NANOSECONDS) <= 0)) {
                return;
            }

            ScheduledFuture<?> next;
            try {
                next = immediate
                        ? scheduler.schedule(this::flush, 0, TimeUnit.MILLISECONDS)
                        : scheduler.schedule(this::flush, queueProperties.getDelay(), queueProperties.getDelayUnit());
            } catch (RejectedExecutionException e) {
                log.debug("Flush was not scheduled, the queue manager is shutting down");
                return;
            }
            ScheduledFuture<?> previous = atomicDelayer.getAndSet(next);
            if (previous != null) {
                previous.cancel(false);
            }
        }
    }

    /**
     * Publishes events for all operations in the batch that contain a publishable event.
     * <p>
     * This method iterates through the batch, checking each operation wrapper for an
     * associated event. If present, the event is published using the configured
     * {@code ApplicationEventPublisher}. A failing listener is logged and does not affect the following flushes.
     *
     * @param batch the list of bulk operation wrappers to process for event publishing.
     * @param uuid  identifier of the batch used in log messages
     */
    private void publishEventsOfBatch(List<BulkOperationWrapper> batch, String uuid) {
        try {
            batch.stream().filter(operationWrapper -> operationWrapper.getPublishableEvent() != null)
                    .forEach(operationWrapper -> eventPublisher.publishEvent(operationWrapper.getPublishableEvent()));
        } catch (Exception e) {
            log.error("Event publishing failed for batch id: {}", uuid, e);
        }
    }
}

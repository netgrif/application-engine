package com.netgrif.application.engine.elastic.service.interfaces;

import com.netgrif.application.engine.objects.workflow.domain.Case;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.SearchScrollHits;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.query.Query;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Synchronous, stateless access to the Elasticsearch indices of the Application Engine.
 * <p>
 * The service has three responsibilities:
 * <ul>
 *     <li><b>index administration</b> - create, delete, open, close indices, put mappings and templates, build index
 *     settings and analyzers,</li>
 *     <li><b>direct document access</b> - index a single document, search and scroll over an index,</li>
 *     <li><b>mass (re)indexing</b> - rebuild the Elasticsearch documents of cases and their tasks from the data stored
 *     in MongoDB ({@link #bulkIndex(boolean, LocalDateTime, Integer, Integer)},
 *     {@link #bulkIndexCases(Collection)}).</li>
 * </ul>
 * Every call is executed immediately on the calling thread. The service does <b>not</b> buffer, batch or retry
 * operations that are produced while the application runs; that is the job of the queue managers
 * ({@link com.netgrif.application.engine.elastic.service.ElasticQueueManager} for cases,
 * {@link com.netgrif.application.engine.elastic.service.ElasticTaskQueueManager} for tasks). See the documentation page
 * <em>Search - Elastic indexing</em> for a comparison.
 * <p>
 * Methods that take {@code Class<?> clazz} and {@code placeholders} resolve the index name from the
 * {@link org.springframework.data.elasticsearch.annotations.Document} annotation of {@code clazz}. An index name
 * written as a SpEL bean reference ({@code #{@elasticCaseIndex}}) is resolved to the value of that bean.
 * Administration methods do not throw; they log the failure and return {@code false} (or {@code null} for methods
 * that return a result object).
 */
public interface IElasticIndexService {

    /**
     * Checks whether an index exists.
     *
     * @param indexName name of the index
     * @return {@code true} if the index exists; {@code false} if it does not exist or the check failed
     */
    boolean indexExists(String indexName);

    /**
     * Reads cases from MongoDB and writes them, together with all their tasks, to Elasticsearch using the bulk API.
     * <p>
     * The cases are selected by their {@code lastModified} timestamp. Only cases modified before the start of this
     * call are processed, so documents that are modified while the reindex runs are left to the next run. When a bulk
     * request fails, it is split in halves and retried; a single operation that keeps failing is logged and skipped.
     * <p>
     * This is the method used by the scheduled reindex (see
     * {@link com.netgrif.application.engine.elastic.service.ReindexingSchedulingService}) and by the
     * {@code /reindex/bulk} endpoint.
     *
     * @param indexAll      if {@code true}, the lower bound is ignored and every case is indexed
     * @param lastRun       lower bound of the modification time; cases modified up to 2 minutes before this value are
     *                      included as well to cover clock differences and in-flight writes. When {@code null}, every
     *                      case is indexed
     * @param caseBatchSize number of cases per bulk request; when {@code null}, the configured
     *                      {@code netgrif.engine.data.elasticsearch.batch.case-batch-size} is used
     * @param taskBatchSize number of tasks per bulk request; when {@code null}, the configured
     *                      {@code netgrif.engine.data.elasticsearch.batch.task-batch-size} is used
     */
    void bulkIndex(boolean indexAll, LocalDateTime lastRun, Integer caseBatchSize, Integer taskBatchSize);

    /**
     * Writes the given cases, together with all their tasks, to Elasticsearch using the bulk API, regardless of
     * whether the documents are already up to date.
     * <p>
     * The tasks are always read from MongoDB, the passed cases are not required to contain them. The cases are
     * processed in batches of the configured {@code netgrif.engine.data.elasticsearch.batch.case-batch-size}.
     * Failing bulk requests are handled the same way as in
     * {@link #bulkIndex(boolean, LocalDateTime, Integer, Integer)}.
     *
     * @param cases the cases to index; {@code null} or an empty collection does nothing
     */
    void bulkIndexCases(Collection<Case> cases);

    /**
     * Creates the index of the given class if it does not exist yet. The index is created with the general index
     * settings, the class specific settings (see {@link #applySettings(HashMap, Class)}), the number of shards and
     * replicas from the {@link org.springframework.data.elasticsearch.annotations.Setting} annotation of the class
     * and, if enabled, the analysis settings (see {@link #prepareAnalysisSettings()}).
     *
     * @param clazz        class annotated with {@link org.springframework.data.elasticsearch.annotations.Document}
     * @param placeholders values for placeholders in the index name
     * @return {@code true} if the index was created; {@code false} if it already exists or the creation failed
     */
    boolean createIndex(Class<?> clazz, String... placeholders);

    /**
     * Builds the {@code analysis} section of the index settings.
     * <p>
     * When the analyzer is disabled, the result is {@code null}. When a settings file is configured
     * ({@code analyzer-path-file}), it is used; if it cannot be read, the default analyzers built from the configured
     * default and default search filters are used instead.
     *
     * @return the analysis settings, or {@code null} when the analyzer is disabled
     */
    Map<String, Object> prepareAnalysisSettings();

    /**
     * Deletes the index of the given class together with all its documents.
     *
     * @param clazz        class annotated with {@link org.springframework.data.elasticsearch.annotations.Document}
     * @param placeholders values for placeholders in the index name
     * @return {@code true} if the index was deleted; {@code false} if it does not exist or the deletion failed
     */
    boolean deleteIndex(Class<?> clazz, String... placeholders);

    /**
     * Generates the mapping from the annotations of the given class, applies the configured mapping settings (see
     * {@link #applyMappingSettings(Document)}) and puts it to the index of the class.
     *
     * @param clazz        class annotated with {@link org.springframework.data.elasticsearch.annotations.Document}
     * @param placeholders values for placeholders in the index name
     * @return {@code true} if the mapping was acknowledged; {@code false} if the request failed
     */
    boolean putMapping(Class<?> clazz, String... placeholders);

    /**
     * Copies the configured mapping settings ({@code mapping-settings}) into the given mapping.
     *
     * @param mapping the mapping to extend; it is modified in place
     */
    void applyMappingSettings(Document mapping);

    /**
     * Indexes a single document immediately and synchronously. The document id is read from the field of
     * {@code source} annotated with {@link org.springframework.data.annotation.Id}.
     * <p>
     * Unlike the administration methods, a failure is not swallowed. For indexing that should not block the caller
     * use the case and task services, which go through the queue managers.
     *
     * @param clazz        class annotated with {@link org.springframework.data.elasticsearch.annotations.Document}
     * @param source       the document to index
     * @param placeholders values for placeholders in the index name
     * @param <T>          type of the document
     * @return the id of the indexed document
     */
    <T> String index(Class<T> clazz, T source, String... placeholders);

    /**
     * Opens a closed index.
     *
     * @param clazz        class annotated with {@link org.springframework.data.elasticsearch.annotations.Document}
     * @param placeholders values for placeholders in the index name
     * @return {@code true} if the request was acknowledged; {@code false} otherwise
     */
    boolean openIndex(Class<?> clazz, String... placeholders);

    /**
     * Closes an index. A closed index cannot be read from or written to until it is opened again.
     *
     * @param clazz        class annotated with {@link org.springframework.data.elasticsearch.annotations.Document}
     * @param placeholders values for placeholders in the index name
     * @return {@code true} if the request was acknowledged; {@code false} otherwise
     */
    boolean closeIndex(Class<?> clazz, String... placeholders);

    /**
     * Executes a search on the index of the given class.
     *
     * @param query        the query to execute
     * @param clazz        class annotated with {@link org.springframework.data.elasticsearch.annotations.Document}
     * @param placeholders values for placeholders in the index name
     * @return the search hits, or {@code null} if the search failed
     */
    SearchHits<?> search(Query query, Class<?> clazz, String... placeholders);

    /**
     * Merges the index settings into the given map. The general settings ({@code index-settings}) are applied first
     * and the settings specific to the simple name of {@code clazz} ({@code class-specific-index-settings}) override
     * them.
     *
     * @param settingMap the map to extend; it is modified in place
     * @param clazz      the class whose specific settings are applied
     */
    void applySettings(HashMap<String, Object> settingMap, Class<?> clazz);

    /**
     * Puts an index template.
     * <p>
     * <b>Note:</b> only the name of the template is sent to Elasticsearch, the {@code source} is currently not applied.
     *
     * @param name   name of the template
     * @param source body of the template
     * @return {@code true} if the request was acknowledged; {@code false} otherwise
     */
    boolean putTemplate(String name, String source);

    /**
     * Starts a scroll search. The scroll context is kept alive for 60 seconds between requests.
     *
     * @param query        the query to execute
     * @param clazz        class annotated with {@link org.springframework.data.elasticsearch.annotations.Document}
     * @param placeholders values for placeholders in the index name
     * @return the first page of the scroll, or {@code null} if the request failed
     * @see #scroll(String, Class, String...)
     * @see #clearScrollHits(List)
     */
    SearchScrollHits<?> scrollFirst(Query query, Class<?> clazz, String... placeholders);

    /**
     * Fetches the next page of a scroll search started by {@link #scrollFirst(Query, Class, String...)}.
     *
     * @param scrollId     id of the scroll context
     * @param clazz        class annotated with {@link org.springframework.data.elasticsearch.annotations.Document}
     * @param placeholders values for placeholders in the index name
     * @return the next page of the scroll, or {@code null} if the request failed
     */
    SearchScrollHits<?> scroll(String scrollId, Class<?> clazz, String... placeholders);

    /**
     * Releases scroll contexts. Call it when a scroll is finished, so Elasticsearch does not keep the resources until
     * the contexts expire.
     *
     * @param scrollIds ids of the scroll contexts to release
     */
    void clearScrollHits(List<String> scrollIds);
}

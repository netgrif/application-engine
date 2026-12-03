package com.netgrif.application.engine.elastic.service;

import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.elastic.domain.ElasticJob;
import com.netgrif.application.engine.objects.elastic.domain.ElasticTask;
import com.netgrif.application.engine.elastic.domain.ElasticTaskJob;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticTaskService;
import com.netgrif.application.engine.elastic.web.requestbodies.ElasticTaskSearchRequest;
import com.netgrif.application.engine.objects.event.events.task.IndexTaskEvent;
import com.netgrif.application.engine.objects.petrinet.domain.PetriNetSearch;
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService;
import com.netgrif.application.engine.search.core.ElasticTaskSearchSupport;
import com.netgrif.application.engine.search.core.GroupProcess;
import com.netgrif.application.engine.search.core.TaskSearchCriteria;
import com.netgrif.application.engine.objects.workflow.domain.Task;
import com.netgrif.application.engine.workflow.service.interfaces.ITaskService;
import com.netgrif.application.engine.workflow.web.requestbodies.taskSearch.TaskSearchCaseRequest;
import com.netgrif.application.engine.objects.petrinet.domain.roles.ProcessRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.BaseQuery;
import org.springframework.data.elasticsearch.core.query.StringQuery;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

@Service
public class ElasticTaskService extends ElasticTaskSearchSupport<ElasticTaskSearchRequest> implements IElasticTaskService {

    protected ITaskService taskService;
    protected DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties;

    @Autowired
    protected IPetriNetService petriNetService;

    @Autowired
    protected ApplicationEventPublisher publisher;

    @Autowired
    private ElasticTaskQueueManager elasticTaskQueueManager;

    @Autowired
    public ElasticTaskService(ElasticsearchOperations template) {
        super(template);
    }

    @Autowired
    @Lazy
    public void setTaskService(ITaskService taskService) {
        this.taskService = taskService;
    }

    @Autowired
    public void setElasticsearchProperties(DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties) {
        this.elasticsearchProperties = elasticsearchProperties;
    }

    @Override
    public void remove(String taskId) {
        ElasticTask task = new com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticTask();
        task.setTaskId(taskId);
        elasticTaskQueueManager.scheduleOperation(new ElasticTaskJob(ElasticJob.REMOVE, task));
    }

    @Override
    public void removeByPetriNetId(String petriNetId) {
        elasticTaskQueueManager.removeTasksByProcess(petriNetId);
    }

    @Override
    public Future<ElasticTask> scheduleTaskIndexing(ElasticTask task) {
        return elasticTaskQueueManager.scheduleOperation(new ElasticTaskJob(ElasticJob.INDEX, task));
    }

    @Async
    @Override
    public void index(ElasticTask task) {
        Future<ElasticTask> taskFuture = elasticTaskQueueManager.scheduleOperation(new ElasticTaskJob(ElasticJob.INDEX, task));
        if (taskFuture instanceof CompletableFuture<ElasticTask>) {
            ((CompletableFuture<ElasticTask>) taskFuture).thenApply(elasticTask -> {
                publisher.publishEvent(new IndexTaskEvent(elasticTask));
                return null;
            });
        }
    }

    @Override
    public void indexNow(ElasticTask task) {
        index(task);
    }

    @Override
    public Page<Task> search(List<ElasticTaskSearchRequest> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        // TODO: impersonation
//        NativeQuery query = buildQuery(requests, user.getSelfOrImpersonated(), pageable, locale, isIntersection);
        Page<com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticTask> indexedTasks = searchIndexed(requests, user, pageable, locale, isIntersection);
        List<String> ids = indexedTasks.getContent().stream().map(indexedTask -> indexedTask.getId()).collect(Collectors.toList());
        List<Task> taskPage = ids.isEmpty() ? Collections.emptyList() : taskService.findAllById(ids);

        return new PageImpl<>(taskPage, pageable, indexedTasks.getTotalElements());
    }

    @Override
    public long count(List<ElasticTaskSearchRequest> requests, LoggedUser user, Locale locale, Boolean isIntersection) {
        // TODO: impersonation
//        NativeQuery query = buildQuery(requests, user.getSelfOrImpersonated(), new FullPageRequest(), locale, isIntersection);
        return countIndexed(requests, user, locale, isIntersection);
    }

    @Override
    protected IndexCoordinates indexCoordinates() {
        return IndexCoordinates.of(elasticsearchProperties.getIndex().get(DataConfigurationProperties.ElasticsearchProperties.TASK_INDEX));
    }

    @Override
    protected List<GroupProcess> resolveGroupProcesses(PetriNetSearch criteria, LoggedUser user, Locale locale) {
        return RuntimeGroupProcesses.resolve(petriNetService, criteria, user, locale);
    }

    @Override
    protected BaseQuery executableQuery(List<? extends ElasticTaskSearchRequest> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        return buildQuery(requests, user, pageable, locale, isIntersection);
    }

    @Override
    protected StringQuery buildQuery(List<? extends ElasticTaskSearchRequest> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        return super.buildQuery(requests, user, pageable, locale, isIntersection);
    }

    @Override
    protected BoolQuery.Builder buildSingleQuery(ElasticTaskSearchRequest request, LoggedUser user, Locale locale) {
        return super.buildSingleQuery(request, user, locale);
    }

    @Override
    protected void buildViewPermissionQuery(BoolQuery.Builder query, LoggedUser user) {
        super.buildViewPermissionQuery(query, user);
    }

    @Override
    protected void addRolesQueryConstraint(ElasticTaskSearchRequest request, LoggedUser user) {
        if (request.role != null && !request.role.isEmpty()) {
            Set<String> roles = new HashSet<>(request.role);
            roles.addAll(user.getProcessRoles().stream().map(ProcessRole::getStringId).toList());
            request.role = new ArrayList<>(roles);
        } else {
            request.role = user.getProcessRoles().stream().map(ProcessRole::getStringId).toList();
        }
    }

    @Override
    protected void buildCaseQuery(ElasticTaskSearchRequest request, BoolQuery.Builder query) {
        super.buildCaseQuery(request, query);
    }

    @Override
    protected Query caseRequestQuery(TaskSearchCriteria.UseCase request) {
        return request instanceof TaskSearchCaseRequest caseRequest ? caseRequestQuery(caseRequest) : super.caseRequestQuery(request);
    }

    protected Query caseRequestQuery(TaskSearchCaseRequest caseRequest) {
        return super.caseRequestQuery(caseRequest);
    }

    @Override
    protected void buildTitleQuery(ElasticTaskSearchRequest request, BoolQuery.Builder query) {
        super.buildTitleQuery(request, query);
    }

    @Override
    protected void buildUserQuery(ElasticTaskSearchRequest request, BoolQuery.Builder query) {
        super.buildUserQuery(request, query);
    }

    @Override
    protected void buildProcessQuery(ElasticTaskSearchRequest request, BoolQuery.Builder query) {
        super.buildProcessQuery(request, query);
    }

    @Override
    protected void buildFullTextQuery(ElasticTaskSearchRequest request, BoolQuery.Builder query) {
        super.buildFullTextQuery(request, query);
    }

    @Override
    protected void buildTransitionQuery(ElasticTaskSearchRequest request, BoolQuery.Builder query) {
        super.buildTransitionQuery(request, query);
    }

    @Override
    protected void buildStringQuery(ElasticTaskSearchRequest request, BoolQuery.Builder query, LoggedUser user) {
        super.buildStringQuery(request, query, user);
    }

    @Override
    protected boolean buildGroupQuery(ElasticTaskSearchRequest request, LoggedUser user, Locale locale, BoolQuery.Builder query) {
        return super.buildGroupQuery(request, user, locale, query);
    }
}

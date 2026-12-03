package com.netgrif.application.engine.elastic.service;

import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.elastic.domain.BulkOperationWrapper;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticCaseMappingService;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.elastic.domain.ElasticCase;
import com.netgrif.application.engine.elastic.domain.ElasticCaseRepository;
import com.netgrif.application.engine.elastic.service.executors.Executor;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticCasePrioritySearch;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticCaseService;
import com.netgrif.application.engine.elastic.web.requestbodies.CaseSearchRequest;
import com.netgrif.application.engine.objects.event.events.workflow.IndexCaseEvent;
import com.netgrif.application.engine.objects.petrinet.domain.PetriNetSearch;
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService;
import com.netgrif.application.engine.search.SearchBulkOperation;
import com.netgrif.application.engine.search.SearchEngineOperations;
import com.netgrif.application.engine.search.core.ElasticCaseSearchSupport;
import com.netgrif.application.engine.search.core.GroupProcess;
import com.netgrif.application.engine.objects.workflow.domain.Case;
import com.netgrif.application.engine.workflow.service.interfaces.IWorkflowService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.*;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.BaseQuery;
import org.springframework.data.elasticsearch.core.query.SourceFilter;
import org.springframework.data.elasticsearch.core.query.StringQuery;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class ElasticCaseService extends ElasticCaseSearchSupport<CaseSearchRequest> implements IElasticCaseService {

    private static final Logger log = LoggerFactory.getLogger(ElasticCaseService.class);

    protected final ElasticCaseRepository repository;
    protected final Executor executors;
    protected DataConfigurationProperties.ElasticsearchProperties elasticProperties;
    protected IPetriNetService petriNetService;
    protected IWorkflowService workflowService;
    protected IElasticCasePrioritySearch elasticCasePrioritySearch;
    protected ApplicationEventPublisher publisher;
    protected ElasticQueueManager caseElasticIndexQueueManager;
    protected ElasticQueueManager caseElasticDeleteQueueManager;
    protected IElasticCaseMappingService caseMappingService;

    public ElasticCaseService(ElasticCaseRepository repository,
                              ElasticsearchOperations template,
                              Executor executors,
                              DataConfigurationProperties.ElasticsearchProperties elasticProperties,
                              @Lazy IPetriNetService petriNetService,
                              @Lazy IWorkflowService workflowService,
                              IElasticCasePrioritySearch elasticCasePrioritySearch,
                              ApplicationEventPublisher publisher,
                              SearchEngineOperations searchEngineOperations,
                              @Lazy IElasticCaseMappingService caseMappingService) {
        super(template);
        this.repository = repository;
        this.executors = executors;
        this.elasticProperties = elasticProperties;
        this.petriNetService = petriNetService;
        this.workflowService = workflowService;
        this.elasticCasePrioritySearch = elasticCasePrioritySearch;
        this.publisher = publisher;
        this.caseElasticIndexQueueManager = new ElasticQueueManager(elasticProperties, searchEngineOperations, publisher);
        this.caseElasticDeleteQueueManager = new ElasticQueueManager(elasticProperties, searchEngineOperations, publisher);
        this.caseMappingService = caseMappingService;
    }

    @PreDestroy
    private void stopQueues() {
        caseElasticIndexQueueManager.shutdown();
        caseElasticDeleteQueueManager.shutdown();
        log.info("Queues for cases have been stopped");
    }

    @Override
    public void remove(String caseId) {
        caseElasticDeleteQueueManager.push(new BulkOperationWrapper(
                SearchBulkOperation.delete(caseIndex(), caseId),
                null
        ));
        log.info("[{}]: Case \"{}\" queued for deletion", caseId, caseId);
    }

    @Override
    public void index(ElasticCase useCase) {
        caseElasticIndexQueueManager.push(BulkOperationWrapper.builder()
                .operation(createIndexOperation(useCase))
                .publishableEvent(new IndexCaseEvent(useCase))
                .build());
        log.debug("[{}]: Case \"{}\" queued for indexing", useCase.getId(), useCase.getTitle());
    }

    @Override
    public void indexNow(ElasticCase useCase) {
        index(useCase);
    }

    @Async
    @Override
    public void update(ElasticCase useCase) {
        if (!repository.existsById(useCase.getId())) {
            log.debug("[{}]: Case \"{}\" not found in index for update, queueing full-case index", useCase.getId(), useCase.getTitle());
            if (this.workflowService != null && this.caseMappingService != null) {
                Case fullCase = this.workflowService.findOne(useCase.getId());
                if (fullCase != null) {
                    index(this.caseMappingService.transform(fullCase));
                    return;
                }
            }
        }
        caseElasticIndexQueueManager.push(BulkOperationWrapper.builder()
                .operation(createUpdateOperation(useCase))
                .publishableEvent(new IndexCaseEvent(useCase))
                .build());
        log.debug("[{}]: Case \"{}\" queued for partial update", useCase.getId(), useCase.getTitle());
    }

    @Override
    public void updateNow(ElasticCase useCase) {
        update(useCase);
    }

    @Override
    public Page<Case> search(List<CaseSearchRequest> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        return search(requests, user, pageable, locale, isIntersection, null);
    }

    @Override
    public Page<Case> search(List<CaseSearchRequest> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection, Collection<String> dataFieldIds) {
        if (requests == null) {
            throw new IllegalArgumentException("Request can not be null!");
        }
        log.debug("Searching for query with logged user [{}]", user.getId());
        // TODO: impersonation
//        LoggedUser loggedOrImpersonated = user.getSelfOrImpersonated();
        LoggedUser loggedOrImpersonated = user;
//        pageable = resolveUnmappedSortAttributes(pageable);
        Page<com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticCase> indexedCases = searchIndexed(requests, loggedOrImpersonated, pageable, locale, isIntersection);
        List<String> ids = indexedCases.getContent().stream().map(indexedCase -> indexedCase.getId()).collect(Collectors.toList());
        List<Case> casePage;
        if (ids.isEmpty()) {
            casePage = Collections.emptyList();
        } else {
            casePage = dataFieldIds == null ? workflowService.findAllById(ids) : workflowService.findAllByIdProjected(ids, dataFieldIds);
        }
        log.debug("Found [{}] total elements of page [{}]", casePage.size(), pageable.getPageNumber());

        return new PageImpl<>(casePage, pageable, indexedCases.getTotalElements());
    }

    @Override
    public long count(List<CaseSearchRequest> requests, LoggedUser user, Locale locale, Boolean isIntersection) {
        // TODO: impersonation
//        LoggedUser loggedOrImpersonated = user.getSelfOrImpersonated();
        LoggedUser loggedOrImpersonated = user;
        return countIndexed(requests, loggedOrImpersonated, locale, isIntersection);
    }

    @Override
    public List<String> fullTextFields() {
        return elasticCasePrioritySearch.fullTextFields();
    }

    @Override
    protected IndexCoordinates indexCoordinates() {
        return IndexCoordinates.of(caseIndex());
    }

    @Override
    protected List<GroupProcess> resolveGroupProcesses(PetriNetSearch criteria, LoggedUser user, Locale locale) {
        return RuntimeGroupProcesses.resolve(petriNetService, criteria, user, locale);
    }

    @Override
    protected BaseQuery executableQuery(List<? extends CaseSearchRequest> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection, SourceFilter sourceFilter) {
        StringQuery query = buildQuery(requests, user, pageable, locale, isIntersection);
        if (query != null) {
            query.addSourceFilter(sourceFilter);
        }
        return query;
    }

    @Override
    protected StringQuery buildQuery(List<? extends CaseSearchRequest> requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        return super.buildQuery(requests, user, pageable, locale, isIntersection);
    }

    @Override
    protected BoolQuery.Builder buildSingleQuery(CaseSearchRequest request, LoggedUser user, Locale locale) {
        return super.buildSingleQuery(request, user, locale);
    }

    @Override
    protected void buildPetriNetQuery(CaseSearchRequest request, LoggedUser user, BoolQuery.Builder query) {
        super.buildPetriNetQuery(request, user, query);
    }

    @Override
    protected void buildAuthorQuery(CaseSearchRequest request, BoolQuery.Builder query) {
        super.buildAuthorQuery(request, query);
    }

    @Override
    protected void buildTaskQuery(CaseSearchRequest request, BoolQuery.Builder query) {
        super.buildTaskQuery(request, query);
    }

    @Override
    protected void buildRoleQuery(CaseSearchRequest request, BoolQuery.Builder query) {
        super.buildRoleQuery(request, query);
    }

    @Override
    protected void buildDataQuery(CaseSearchRequest request, BoolQuery.Builder query) {
        super.buildDataQuery(request, query);
    }

    @Override
    protected void buildTagsQuery(CaseSearchRequest request, BoolQuery.Builder query) {
        super.buildTagsQuery(request, query);
    }

    @Override
    protected void buildFullTextQuery(CaseSearchRequest request, BoolQuery.Builder query) {
        super.buildFullTextQuery(request, query);
    }

    @Override
    protected void buildStringQuery(CaseSearchRequest request, BoolQuery.Builder query, LoggedUser user) {
        super.buildStringQuery(request, query, user);
    }

    @Override
    protected void buildCaseIdQuery(CaseSearchRequest request, BoolQuery.Builder query) {
        super.buildCaseIdQuery(request, query);
    }

    @Override
    protected void buildUriNodeIdQuery(CaseSearchRequest request, BoolQuery.Builder query) {
        super.buildUriNodeIdQuery(request, query);
    }

    @Override
    protected boolean buildGroupQuery(CaseSearchRequest request, LoggedUser user, Locale locale, BoolQuery.Builder query) {
        return super.buildGroupQuery(request, user, locale, query);
    }

    @Override
    protected Pageable resolveUnmappedSortAttributes(Pageable pageable) {
        return super.resolveUnmappedSortAttributes(pageable);
    }

    private String caseIndex() {
        return elasticProperties.getIndex().get(DataConfigurationProperties.ElasticsearchProperties.CASE_INDEX);
    }

    private SearchBulkOperation createIndexOperation(ElasticCase useCase) {
        return SearchBulkOperation.index(caseIndex(), useCase.getId(), template.getElasticsearchConverter().mapObject(useCase));
    }

    private SearchBulkOperation createUpdateOperation(ElasticCase useCase) {
        return SearchBulkOperation.update(caseIndex(), useCase.getId(), template.getElasticsearchConverter().mapObject(useCase));
    }
}

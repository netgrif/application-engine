package com.netgrif.application.engine.elastic.service;

import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.elastic.domain.ElasticPetriNetRepository;
import com.netgrif.application.engine.elastic.service.executors.Executor;
import com.netgrif.application.engine.elastic.service.interfaces.IElasticPetriNetService;
import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.elastic.domain.ElasticPetriNet;
import com.netgrif.application.engine.objects.petrinet.domain.PetriNet;
import com.netgrif.application.engine.objects.petrinet.domain.PetriNetSearch;
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService;
import com.netgrif.application.engine.petrinet.web.responsebodies.PetriNetReference;
import com.netgrif.application.engine.search.core.ElasticPetriNetSearchSupport;
import com.netgrif.application.engine.search.core.GroupProcess;
import com.netgrif.application.engine.search.core.PetriNetSearchCriteria;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.BaseQuery;
import org.springframework.data.elasticsearch.core.query.StringQuery;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
@Slf4j
public class ElasticPetriNetService extends ElasticPetriNetSearchSupport<PetriNetSearch> implements IElasticPetriNetService {

    private final ElasticPetriNetRepository repository;

    private final Executor executors;

    private IPetriNetService petriNetService;

    protected DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties;

    public ElasticPetriNetService(ElasticPetriNetRepository repository, Executor executors, ElasticsearchOperations template, DataConfigurationProperties.ElasticsearchProperties elasticsearchProperties) {
        super(template);
        this.repository = repository;
        this.executors = executors;
        this.elasticsearchProperties = elasticsearchProperties;
    }

    @Lazy
    @Autowired
    public void setPetriNetService(IPetriNetService petriNetService) {
        this.petriNetService = petriNetService;
    }

    @Override
    public void index(ElasticPetriNet net) {
        executors.execute(net.getId(), () -> {
            try {
                Optional<com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticPetriNet> elasticPetriNetOptional = repository.findById(net.getId());
                if (elasticPetriNetOptional.isEmpty()) {
                    repository.save((com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticPetriNet) net);
                } else {
                    com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticPetriNet elasticNet = elasticPetriNetOptional.get();
                    elasticNet.update(net);
                    repository.save(elasticNet);
                }
                log.debug("[{}]: PetriNet \"{}\" indexed", net.getId(), net.getTitle());
            } catch (InvalidDataAccessApiUsageException ignored) {
                log.debug("[{}]: PetriNet \"{}\" has duplicates, will be reindexed", net.getId(), net.getTitle());
                repository.deleteAllById(net.getId());
                repository.save((com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticPetriNet) net);
                log.debug("[{}]: PetriNet \"{}\" indexed", net.getId(), net.getTitle());
            }
        });
    }

    @Override
    public void indexNow(ElasticPetriNet net) {
        index(net);
    }

    @Override
    public void remove(String id) {
        executors.execute(id, () -> {
            repository.deleteAllById(id);
            log.info("[{}]: PetriNet \"{}\" deleted", id, id);
        });
    }

    /**
     * Method for search of PetriNets in Elastic
     *
     * @param requests       - search body, for now only title working
     * @param user           - logged user
     * @param pageable       - pageable for paging
     * @param locale         - internacionalization
     * @param isIntersection - property for merging filter, not implemented now, use false
     * @return Page<PetriNetReference> - page of PetriNetReferences
     */
    @Override
    public Page<PetriNetReference> search(PetriNetSearch requests, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        if (requests == null) {
            throw new IllegalArgumentException("Request can not be null!");
        }
        log.debug("Searching for PetriNet query with logged user [{}]", user.getId());
        // TODO: impersonation
//        LoggedUser loggedOrImpersonated = user.getSelfOrImpersonated();
        LoggedUser loggedOrImpersonated = user;
        Page<com.netgrif.application.engine.adapter.spring.elastic.domain.ElasticPetriNet> indexedNets = searchIndexed(requests, loggedOrImpersonated, pageable, locale, isIntersection);
        List<String> ids = indexedNets.getContent().stream().map(indexedNet -> indexedNet.getId()).collect(Collectors.toList());
        List<PetriNet> netPage = ids.isEmpty() ? Collections.emptyList() : petriNetService.findAllById(ids);
        log.debug("Found [{}] total elements of page [{}]", netPage.size(), pageable.getPageNumber());

        return new PageImpl<>(netPage.stream().map(net -> new PetriNetReference(net, locale)).collect(Collectors.toList()), pageable, indexedNets.getTotalElements());
    }

    @Override
    protected IndexCoordinates indexCoordinates() {
        return IndexCoordinates.of(elasticsearchProperties.getIndex().get(DataConfigurationProperties.ElasticsearchProperties.PETRI_NET_INDEX));
    }

    @Override
    protected PetriNetSearchCriteria criteria(PetriNetSearch request) {
        return PetriNetSearchCriteria.from(request);
    }

    @Override
    protected List<GroupProcess> resolveGroupProcesses(PetriNetSearch criteria, LoggedUser user, Locale locale) {
        return RuntimeGroupProcesses.resolve(petriNetService, criteria, user, locale);
    }

    @Override
    protected BaseQuery executableQuery(PetriNetSearch request, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        return buildQuery(request, user, pageable, locale, isIntersection);
    }

    @Override
    protected StringQuery buildQuery(PetriNetSearch request, LoggedUser user, Pageable pageable, Locale locale, Boolean isIntersection) {
        return super.buildQuery(request, user, pageable, locale, isIntersection);
    }

    @Override
    protected BoolQuery.Builder buildSingleQuery(PetriNetSearch request, LoggedUser user, Locale locale) {
        return super.buildSingleQuery(request, user, locale);
    }

    @Override
    protected void buildFullTextQuery(PetriNetSearch request, BoolQuery.Builder query) {
        super.buildFullTextQuery(request, query);
    }

    @Override
    protected boolean buildGroupQuery(PetriNetSearch request, LoggedUser user, Locale locale, BoolQuery.Builder query) {
        return super.buildGroupQuery(request, user, locale, query);
    }
}

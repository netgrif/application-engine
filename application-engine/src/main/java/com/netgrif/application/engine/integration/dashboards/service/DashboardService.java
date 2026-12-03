package com.netgrif.application.engine.integration.dashboards.service;

import com.netgrif.application.engine.configuration.properties.DataConfigurationProperties;
import com.netgrif.application.engine.integration.dashboards.service.interfaces.IDashboardService;
import com.netgrif.application.engine.search.SearchConnectionSupport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Service
public class DashboardService implements IDashboardService {

    @Autowired
    private DataConfigurationProperties.ElasticsearchProperties properties;

    @Override
    public String searchByQuery(String searchBody, String type) {
        String index = properties.getIndex().get(type);
        if (index == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown dashboard type: " + type);
        }
        HttpHeaders headers = makeHeaders();
        SearchConnectionSupport connectionSupport = new SearchConnectionSupport(properties, null);
        String scheme = connectionSupport.usesSsl() ? "https://" : "http://";
        String elasticSearcHost = scheme + connectionSupport.sanitizedUrls().getFirst() + "/" + index + "/_search";
        String responseBody;
        HttpEntity entity = new HttpEntity<>(searchBody, headers);
        RestTemplate elasticRestTemplate = new RestTemplate();
        ResponseEntity<String> response = elasticRestTemplate.exchange(
                elasticSearcHost, HttpMethod.POST, entity, String.class);
        responseBody = response.getBody();
        return "{" + responseBody.substring(responseBody.indexOf("\"aggregations"));
    }

    private HttpHeaders makeHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }
}

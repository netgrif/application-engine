package com.netgrif.application.engine.elastic.web.requestbodies;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.netgrif.application.engine.elastic.service.ElasticsearchQuerySanitizer;
import com.netgrif.application.engine.search.core.CaseSearchCriteria;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CaseSearchRequest implements Serializable, CaseSearchCriteria {

    @Serial
    private static final long serialVersionUID = 5468800723081186371L;

    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    public List<PetriNet> process;

    @Deprecated(since = "6.3.0")
    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    public List<String> processIdentifier;

    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    public List<Author> author;

    public Map<String, String> data;

    public String fullText;

    public String uriNodeId;

    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    public List<String> transition;

    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    public List<String> role;

    public String query;

    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    public List<String> id;

    /**
     * @deprecated since 7.0.0 Please use {@link #id} instead. Will be removed in future releases.
     */
    @Deprecated(since = "7.0.0")
    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    public List<String> stringId;

    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    public List<String> group;

    public Map<String, String> tags;

    public CaseSearchRequest(Map<String, Object> request) {
        if (request.containsKey("process") && request.get("process") instanceof List) {
            List<String> processIdentifiers = (List<String>) request.get("process");
            this.process = processIdentifiers.stream().map(PetriNet::new).collect(Collectors.toList());
        }
        if (request.containsKey("processIdentifier") && request.get("processIdentifier") instanceof List) {
            this.processIdentifier = (List<String>) request.get("processIdentifier");
        }
        if (request.containsKey("author") && request.get("author") instanceof List) {
            List<Map<String, String>> authors = (List<Map<String, String>>) request.get("author");
            this.author = authors.stream().map(map -> {
                Author authorRequest = new Author();
                if (map.containsKey("id")) {
                    authorRequest.id = map.get("id");
                }
                if (map.containsKey("name")) {
                    authorRequest.name = map.get("name");
                }
                if (map.containsKey("username")) {
                    authorRequest.username = map.get("username");
                }
                if (map.containsKey("realm")) {
                    authorRequest.realm = map.get("realm");
                }
                if (authorRequest.id == null
                            && authorRequest.name == null
                            && authorRequest.username == null
                            && authorRequest.realm == null) {
                    throw new IllegalArgumentException("Author filter must contain at least one of: id, name, username, realm");
                }
                return authorRequest;
            }).collect(Collectors.toList());
        }
        if (request.containsKey("data") && request.get("data") instanceof Map) {
            this.data = (Map<String, String>) request.get("data");
        }
        if (request.containsKey("fullText") && request.get("fullText") instanceof String) {
            String originalFullText = (String) request.get("fullText");
            this.fullText = ElasticsearchQuerySanitizer.sanitize(originalFullText);
        }
        if (request.containsKey("transition") && request.get("transition") instanceof List) {
            this.transition = (List<String>) request.get("transition");
        }
        if (request.containsKey("role") && request.get("role") instanceof List) {
            this.role = (List<String>) request.get("role");
        }
        if (request.containsKey("query") && request.get("query") instanceof String) {
            this.query = (String) request.get("query");
        }
        if (request.containsKey("stringId") && request.get("stringId") instanceof List) {
            this.stringId = (List<String>) request.get("stringId");
        }
        if (request.containsKey("group") && request.get("group") instanceof List) {
            this.group = (List<String>) request.get("group");
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PetriNet implements Serializable, CaseSearchCriteria.Process {

        @Serial
        private static final long serialVersionUID = 4251438418424494690L;

        public String identifier;

        public String processId;

        public PetriNet(String identifier) {
            this.identifier = identifier;
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Author implements Serializable, CaseSearchCriteria.Author {

        @Serial
        private static final long serialVersionUID = -4013905721499512553L;

        public String id;

        public String name;

        public String username;

        public String realm;
    }
}

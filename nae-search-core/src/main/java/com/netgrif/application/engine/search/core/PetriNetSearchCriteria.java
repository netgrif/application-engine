package com.netgrif.application.engine.search.core;

import com.netgrif.application.engine.objects.petrinet.domain.PetriNetSearch;
import java.util.List;
import java.util.Objects;

public interface PetriNetSearchCriteria {
    String getTitle();
    List<String> getGroup();

    static PetriNetSearchCriteria from(PetriNetSearch request) {
        Objects.requireNonNull(request, "Request can not be null!");
        return new PetriNetSearchCriteria() {
            public String getTitle() { return request.getTitle(); }
            public List<String> getGroup() { return request.getGroup(); }
        };
    }
}

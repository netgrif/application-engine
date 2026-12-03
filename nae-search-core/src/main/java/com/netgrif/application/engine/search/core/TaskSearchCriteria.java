package com.netgrif.application.engine.search.core;

import java.util.List;
import java.util.Map;

public interface TaskSearchCriteria {
    List<String> getRole();
    List<? extends UseCase> getUseCase();
    List<String> getTitle();
    List<String> getUser();
    List<? extends Process> getProcess();
    List<String> getTransitionId();
    String getFullText();
    List<String> getGroup();
    Map<String, String> getTags();
    String getQuery();

    interface UseCase {
        String getId();
        String getTitle();
    }

    interface Process {
        String getIdentifier();
    }
}

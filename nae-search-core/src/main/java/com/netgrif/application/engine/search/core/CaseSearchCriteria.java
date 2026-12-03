package com.netgrif.application.engine.search.core;

import java.util.List;
import java.util.Map;

public interface CaseSearchCriteria {
    List<? extends Process> getProcess();
    List<? extends Author> getAuthor();
    Map<String, String> getData();
    String getFullText();
    String getUriNodeId();
    List<String> getTransition();
    List<String> getRole();
    String getQuery();
    List<String> getId();
    List<String> getStringId();
    List<String> getGroup();
    Map<String, String> getTags();

    interface Process {
        String getIdentifier();
        String getProcessId();
    }

    interface Author {
        String getId();
        String getName();
        String getUsername();
        String getRealm();
    }
}

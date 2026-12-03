package com.netgrif.application.engine.workflow.web.requestbodies.taskSearch;

import com.netgrif.application.engine.search.core.TaskSearchCriteria;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class TaskSearchCaseRequest implements Serializable, TaskSearchCriteria.UseCase {

    private static final long serialVersionUID = 757156715249997075L;

    public String id;
    public String title;
}

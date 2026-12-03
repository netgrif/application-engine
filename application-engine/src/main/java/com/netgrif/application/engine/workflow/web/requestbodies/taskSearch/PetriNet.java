package com.netgrif.application.engine.workflow.web.requestbodies.taskSearch;

import com.netgrif.application.engine.search.core.TaskSearchCriteria;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PetriNet implements TaskSearchCriteria.Process {
    public String identifier;
}

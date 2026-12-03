package com.netgrif.application.engine.elastic.domain;


import com.netgrif.application.engine.search.SearchBulkOperation;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.util.EventObject;

@Data
@Builder
@AllArgsConstructor
public class BulkOperationWrapper {

    private SearchBulkOperation operation;

    private EventObject publishableEvent;
}

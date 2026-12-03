package com.netgrif.application.engine.elastic.service;

import com.netgrif.application.engine.objects.auth.domain.LoggedUser;
import com.netgrif.application.engine.objects.petrinet.domain.PetriNetSearch;
import com.netgrif.application.engine.petrinet.service.interfaces.IPetriNetService;
import com.netgrif.application.engine.petrinet.web.responsebodies.PetriNetReference;
import com.netgrif.application.engine.search.core.GroupProcess;
import com.netgrif.application.engine.utils.FullPageRequest;

import java.util.List;
import java.util.Locale;

final class RuntimeGroupProcesses {

    private RuntimeGroupProcesses() {
    }

    static List<GroupProcess> resolve(IPetriNetService petriNetService, PetriNetSearch criteria, LoggedUser user, Locale locale) {
        return petriNetService.search(criteria, user, new FullPageRequest(), locale).getContent().stream()
                .map(RuntimeGroupProcesses::toGroupProcess)
                .toList();
    }

    private static GroupProcess toGroupProcess(PetriNetReference reference) {
        return new GroupProcess(reference.getStringId(), reference.getIdentifier());
    }
}

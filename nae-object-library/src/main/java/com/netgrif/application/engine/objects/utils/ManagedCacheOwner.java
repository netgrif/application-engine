package com.netgrif.application.engine.objects.utils;

import java.util.Map;

/**
 * Implemented by beans which own {@link InvalidationSafeCache}s that may be inspected and reconfigured at runtime
 * (e.g. through the {@code ttlCaches} actuator endpoint).
 */
public interface ManagedCacheOwner {

    /**
     * @return the caches owned by this bean, by a name which is unique across the whole application. The name is part
     * of the management API, so it should not change.
     */
    Map<String, InvalidationSafeCache<?, ?>> getManagedCaches();
}

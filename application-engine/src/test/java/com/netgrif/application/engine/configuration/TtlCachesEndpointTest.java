package com.netgrif.application.engine.configuration;

import com.netgrif.application.engine.configuration.TtlCachesEndpoint.TtlCacheInfo;
import com.netgrif.application.engine.objects.utils.InvalidationSafeCache;
import com.netgrif.application.engine.objects.utils.ManagedCacheOwner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.actuate.endpoint.InvalidEndpointRequestException;
import org.springframework.boot.actuate.endpoint.web.WebEndpointResponse;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TtlCachesEndpointTest {

    private InvalidationSafeCache<String, String> roleCache;
    private InvalidationSafeCache<String, String> authorityCache;
    private TtlCachesEndpoint endpoint;

    @BeforeEach
    void setUp() {
        roleCache = new InvalidationSafeCache<>(Duration.ofSeconds(30), 10_000);
        authorityCache = new InvalidationSafeCache<>(Duration.ofSeconds(30), 1_000);
        endpoint = endpointOf(
                owner(Map.of("processRole", roleCache)),
                owner(Map.of("authority", authorityCache)));
    }

    private static ManagedCacheOwner owner(Map<String, InvalidationSafeCache<?, ?>> caches) {
        return () -> caches;
    }

    private static TtlCachesEndpoint endpointOf(ManagedCacheOwner... owners) {
        StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
        for (int i = 0; i < owners.length; i++) {
            beanFactory.addBean("owner" + i, owners[i]);
        }
        return new TtlCachesEndpoint(beanFactory.getBeanProvider(ManagedCacheOwner.class));
    }

    @Test
    void listsCachesOfAllOwners() {
        Map<String, TtlCacheInfo> caches = endpoint.caches();

        assertEquals(2, caches.size());
        TtlCacheInfo role = caches.get("processRole");
        assertTrue(role.enabled());
        assertEquals("PT30S", role.settings().ttl());
        assertEquals(10_000, role.settings().maxSize());
        assertEquals("PT30S", role.initial().ttl());
        assertEquals(1_000, caches.get("authority").settings().maxSize());
    }

    @Test
    void returnsOneCacheOrNotFound() {
        WebEndpointResponse<TtlCacheInfo> found = endpoint.cache("authority");
        assertEquals(WebEndpointResponse.STATUS_OK, found.getStatus());
        assertEquals("authority", found.getBody().name());

        assertEquals(WebEndpointResponse.STATUS_NOT_FOUND, endpoint.cache("unknown").getStatus());
    }

    @Test
    void updatesTtlAndKeepsMaxSize() {
        WebEndpointResponse<TtlCacheInfo> response = endpoint.update("processRole", "5m", null, null);

        assertEquals(WebEndpointResponse.STATUS_OK, response.getStatus());
        assertEquals("PT5M", response.getBody().settings().ttl());
        assertEquals(10_000, response.getBody().settings().maxSize());
        assertEquals(Duration.ofMinutes(5), roleCache.getSettings().ttl());
        // the other cache and the startup values are untouched
        assertEquals(Duration.ofSeconds(30), authorityCache.getSettings().ttl());
        assertEquals("PT30S", response.getBody().initial().ttl());
    }

    @Test
    void updatesMaxSizeAndKeepsTtl() {
        endpoint.update("processRole", null, 50L, null);

        assertEquals(new InvalidationSafeCache.Settings(Duration.ofSeconds(30), 50), roleCache.getSettings());
    }

    @Test
    void zeroTtlDisablesCache() {
        WebEndpointResponse<TtlCacheInfo> response = endpoint.update("authority", "0s", null, null);

        assertFalse(response.getBody().enabled());
        assertFalse(authorityCache.isEnabled());
    }

    @Test
    void acceptsIsoAndSimpleDurationFormats() {
        endpoint.update("authority", "PT2M", null, null);
        assertEquals(Duration.ofMinutes(2), authorityCache.getSettings().ttl());

        endpoint.update("authority", "1500ms", null, null);
        assertEquals(Duration.ofMillis(1500), authorityCache.getSettings().ttl());
    }

    @Test
    void resetRestoresStartupValues() {
        endpoint.update("processRole", "0s", 1L, null);

        WebEndpointResponse<TtlCacheInfo> response = endpoint.update("processRole", null, null, true);

        assertTrue(response.getBody().enabled());
        assertEquals("PT30S", response.getBody().settings().ttl());
        assertEquals(10_000, response.getBody().settings().maxSize());
    }

    @Test
    void rejectsInvalidUpdates() {
        assertThrows(InvalidEndpointRequestException.class, () -> endpoint.update("processRole", null, null, null));
        assertThrows(InvalidEndpointRequestException.class, () -> endpoint.update("processRole", null, null, false));
        assertThrows(InvalidEndpointRequestException.class, () -> endpoint.update("processRole", "abc", null, null));
        assertThrows(InvalidEndpointRequestException.class, () -> endpoint.update("processRole", "30", null, null));
        assertThrows(InvalidEndpointRequestException.class, () -> endpoint.update("processRole", "5m", null, true));
        assertThrows(InvalidEndpointRequestException.class, () -> endpoint.update("processRole", null, 5L, true));

        // nothing was changed by the rejected requests
        assertEquals(new InvalidationSafeCache.Settings(Duration.ofSeconds(30), 10_000), roleCache.getSettings());
    }

    @Test
    void updateOfUnknownCacheIsNotFound() {
        assertEquals(WebEndpointResponse.STATUS_NOT_FOUND, endpoint.update("unknown", "5m", null, null).getStatus());
        assertEquals(WebEndpointResponse.STATUS_NOT_FOUND, endpoint.clear("unknown").getStatus());
    }

    @Test
    void clearDropsEntriesButKeepsSettings() {
        AtomicInteger loads = new AtomicInteger();
        roleCache.get("k", key -> "v" + loads.incrementAndGet());
        assertEquals(1, roleCache.getEstimatedSize());

        WebEndpointResponse<TtlCacheInfo> response = endpoint.clear("processRole");

        assertEquals(WebEndpointResponse.STATUS_OK, response.getStatus());
        assertNotNull(response.getBody());
        assertEquals(0, response.getBody().estimatedSize());
        assertEquals("v2", roleCache.get("k", key -> "v" + loads.incrementAndGet()));
        assertEquals(Duration.ofSeconds(30), roleCache.getSettings().ttl());
    }

    @Test
    void duplicateCacheNamesAreRejected() {
        TtlCachesEndpoint duplicate = endpointOf(
                owner(Map.of("authority", authorityCache)),
                owner(Map.of("authority", roleCache)));

        assertThrows(IllegalStateException.class, duplicate::caches);
    }
}

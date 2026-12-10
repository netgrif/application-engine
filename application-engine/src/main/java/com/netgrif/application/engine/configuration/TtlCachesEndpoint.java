package com.netgrif.application.engine.configuration;

import com.netgrif.application.engine.objects.utils.InvalidationSafeCache;
import com.netgrif.application.engine.objects.utils.ManagedCacheOwner;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.endpoint.InvalidEndpointRequestException;
import org.springframework.boot.actuate.endpoint.annotation.DeleteOperation;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.Selector;
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation;
import org.springframework.boot.actuate.endpoint.web.WebEndpointResponse;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Actuator endpoint for inspecting and changing the settings of the Caffeine based TTL caches
 * ({@link InvalidationSafeCache}) while the application is running.
 * <p>
 * Changes are kept in memory of the node that handled the request only: they are lost on restart (the configured
 * properties apply again) and they do not propagate to other nodes of a cluster, so each node has to be called.
 * </p>
 * <ul>
 *     <li>{@code GET /manage/ttlCaches} - all caches</li>
 *     <li>{@code GET /manage/ttlCaches/{name}} - one cache</li>
 *     <li>{@code POST /manage/ttlCaches/{name}} with {@code {"ttl": "5m", "maxSize": 500}} - changes the time to live
 *     and/or the maximum size, at least one of them is required. A zero or negative value disables the cache. With
 *     {@code {"reset": true}} the values the cache was started with are restored.</li>
 *     <li>{@code DELETE /manage/ttlCaches/{name}} - drops all entries of the cache, its settings stay unchanged</li>
 * </ul>
 */
@Slf4j
@Component
@Endpoint(id = "ttlCaches")
public class TtlCachesEndpoint {

    private static final Pattern UNIT_LESS_NUMBER = Pattern.compile("^[+-]?\\d+$");

    private final ObjectProvider<ManagedCacheOwner> cacheOwners;

    public TtlCachesEndpoint(ObjectProvider<ManagedCacheOwner> cacheOwners) {
        this.cacheOwners = cacheOwners;
    }

    @ReadOperation
    public Map<String, TtlCacheInfo> caches() {
        Map<String, TtlCacheInfo> result = new TreeMap<>();
        findCaches().forEach((name, cache) -> result.put(name, describe(name, cache)));
        return result;
    }

    @ReadOperation
    public WebEndpointResponse<TtlCacheInfo> cache(@Selector String name) {
        InvalidationSafeCache<?, ?> cache = findCaches().get(name);
        if (cache == null) {
            return notFound();
        }
        return ok(describe(name, cache));
    }

    /**
     * @param name    name of the cache
     * @param ttl     new time to live, e.g. {@code 30s}, {@code 5m} or {@code PT5M}; a unit is mandatory
     * @param maxSize new maximum number of entries
     * @param reset   {@code true} to restore the settings the cache was started with, cannot be combined with the other
     *                parameters
     */
    @WriteOperation
    public synchronized WebEndpointResponse<TtlCacheInfo> update(@Selector String name, @Nullable String ttl,
                                                                 @Nullable Long maxSize, @Nullable Boolean reset) {
        InvalidationSafeCache<?, ?> cache = findCaches().get(name);
        if (cache == null) {
            return notFound();
        }
        InvalidationSafeCache.Settings before = cache.getSettings();
        if (Boolean.TRUE.equals(reset)) {
            if (ttl != null || maxSize != null) {
                throw new InvalidEndpointRequestException("'reset' cannot be combined with 'ttl' or 'maxSize'", "Invalid request");
            }
            cache.resetSettings();
        } else {
            if (ttl == null && maxSize == null) {
                throw new InvalidEndpointRequestException("At least one of 'ttl', 'maxSize' or 'reset' is required", "Invalid request");
            }
            cache.reconfigure(ttl == null ? before.ttl() : parseTtl(ttl), maxSize == null ? before.maxSize() : maxSize);
        }
        log.info("TTL cache '{}' changed from {} to {} by {}", name, before, cache.getSettings(), currentUser());
        return ok(describe(name, cache));
    }

    @DeleteOperation
    public WebEndpointResponse<TtlCacheInfo> clear(@Selector String name) {
        InvalidationSafeCache<?, ?> cache = findCaches().get(name);
        if (cache == null) {
            return notFound();
        }
        cache.clear();
        log.info("TTL cache '{}' cleared by {}", name, currentUser());
        return ok(describe(name, cache));
    }

    private Map<String, InvalidationSafeCache<?, ?>> findCaches() {
        Map<String, InvalidationSafeCache<?, ?>> caches = new TreeMap<>();
        cacheOwners.orderedStream().forEach(owner -> owner.getManagedCaches().forEach((name, cache) -> {
            if (caches.putIfAbsent(name, cache) != null) {
                throw new IllegalStateException("Duplicate managed cache name '" + name + "'");
            }
        }));
        return caches;
    }

    private Duration parseTtl(String ttl) {
        String value = ttl.trim();
        if (UNIT_LESS_NUMBER.matcher(value).matches()) {
            throw new InvalidEndpointRequestException("'ttl' needs a unit, e.g. 30s, 5m or PT5M", "Invalid request");
        }
        try {
            return DurationStyle.detectAndParse(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidEndpointRequestException("'ttl' is not a valid duration: " + ttl, "Invalid request");
        }
    }

    private static TtlCacheInfo describe(String name, InvalidationSafeCache<?, ?> cache) {
        return new TtlCacheInfo(name, cache.isEnabled(), TtlCacheSettings.of(cache.getSettings()),
                TtlCacheSettings.of(cache.getInitialSettings()), cache.getEstimatedSize());
    }

    private static String currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? "unknown" : authentication.getName();
    }

    private static WebEndpointResponse<TtlCacheInfo> ok(TtlCacheInfo info) {
        return new WebEndpointResponse<>(info, WebEndpointResponse.STATUS_OK);
    }

    private static WebEndpointResponse<TtlCacheInfo> notFound() {
        return new WebEndpointResponse<>(WebEndpointResponse.STATUS_NOT_FOUND);
    }

    /**
     * @param name         name of the cache
     * @param enabled      {@code false} when a zero or negative ttl or maximum size switched the cache off
     * @param settings     current settings
     * @param initial      settings the cache was started with, restored by {@code reset}
     * @param estimatedSize approximate number of cached entries
     */
    public record TtlCacheInfo(String name, boolean enabled, TtlCacheSettings settings, TtlCacheSettings initial,
                               long estimatedSize) {
    }

    /**
     * @param ttl     time to live in ISO-8601 format, e.g. {@code PT30S}
     * @param maxSize maximum number of entries
     */
    public record TtlCacheSettings(String ttl, long maxSize) {

        static TtlCacheSettings of(InvalidationSafeCache.Settings settings) {
            return new TtlCacheSettings(settings.ttl().toString(), settings.maxSize());
        }
    }
}

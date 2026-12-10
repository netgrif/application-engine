package com.netgrif.application.engine.objects.utils;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Policy;
import com.github.benmanes.caffeine.cache.Ticker;
import lombok.Getter;

import java.time.Duration;
import java.util.function.Function;

/**
 * In-memory cache for small, rarely changing lookups (e.g. process roles, authorities) that are read many times per
 * request. Storage, expiry and size-based eviction are done by Caffeine; this class only adds the guarantee that a
 * value which was loaded while an invalidation happened is never cached.
 * <p>
 * Why not plain {@code Cache.get(key, loader)}: Caffeine's {@code invalidateAll()} does not affect a load that is
 * already running, so that load would still publish its (possibly stale) value after the invalidation. In addition,
 * a loader running inside {@code get(key, loader)} must not touch the same cache (it fails with "Recursive update").
 * Here the loader runs outside of any lock and outside of Caffeine, and only the publication of its result is
 * coordinated with invalidation.
 * </p>
 * <p>
 * Writers should call {@link #invalidate(Object)} or {@link #clear()} <em>after</em> persisting the change. The time
 * to live bounds how long a change made outside of the owning service stays invisible. As with any check-then-load
 * cache, several threads may load the same missing key at the same time.
 * </p>
 * <p>
 * A time to live of zero or less, or a maximum size of zero or less, disables caching: the loader is called on every
 * {@link #get}.
 * </p>
 * <p>
 * The time to live and the maximum size can be changed while the cache is in use, see
 * {@link #reconfigure(Duration, long)}. The values given to the constructor are remembered and can be restored with
 * {@link #resetSettings()}.
 * </p>
 *
 * @param <K> key type
 * @param <V> value type, {@code null} values are never cached
 */
public class InvalidationSafeCache<K, V> {

    /**
     * Values the underlying Caffeine cache is built with while caching is disabled. They are never used for storing
     * anything, they only keep the Caffeine expiration and eviction policies available for a later reconfiguration.
     */
    private static final Duration DISABLED_PLACEHOLDER_TTL = Duration.ofMinutes(1);
    private static final long DISABLED_PLACEHOLDER_MAX_SIZE = 1;

    /**
     * Time to live and maximum size of a cache. A zero or negative value of either one means that caching is disabled.
     *
     * @param ttl     how long an entry stays valid after it was loaded, never {@code null}
     * @param maxSize maximum number of entries
     */
    public record Settings(Duration ttl, long maxSize) {

        public Settings {
            ttl = ttl == null ? Duration.ZERO : ttl;
        }

        public boolean enabled() {
            return !ttl.isZero() && !ttl.isNegative() && maxSize > 0;
        }
    }

    private final Cache<K, V> cache;

    private final Policy.FixedExpiration<K, V> expirationPolicy;

    private final Policy.Eviction<K, V> evictionPolicy;

    @Getter
    private final Settings initialSettings;

    /**
     * Guards publication of loaded values together with invalidation and reconfiguration, so that a load which
     * started before an invalidation can never publish its (possibly stale) result after it.
     */
    private final Object publishLock = new Object();

    /**
     * Incremented, under {@link #publishLock}, by every invalidation. A load publishes its value only if the
     * generation is still the one it observed before it started loading.
     */
    private volatile long generation;

    /**
     * Current settings, replaced under {@link #publishLock}.
     */
    @Getter
    private volatile Settings settings;

    public InvalidationSafeCache(Duration ttl, long maxSize) {
        this(ttl, maxSize, Ticker.systemTicker());
    }

    InvalidationSafeCache(Duration ttl, long maxSize, Ticker ticker) {
        this.initialSettings = new Settings(ttl, maxSize);
        this.settings = initialSettings;
        boolean enabled = initialSettings.enabled();
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(enabled ? initialSettings.ttl() : DISABLED_PLACEHOLDER_TTL)
                .maximumSize(enabled ? initialSettings.maxSize() : DISABLED_PLACEHOLDER_MAX_SIZE)
                .ticker(ticker)
                .build();
        this.expirationPolicy = cache.policy().expireAfterWrite().orElseThrow();
        this.evictionPolicy = cache.policy().eviction().orElseThrow();
    }

    /**
     * Returns the cached value for the key, or loads it with the given loader when it is missing or expired.
     * The loader may return {@code null}, which is returned to the caller but not cached.
     */
    public V get(K key, Function<K, V> loader) {
        if (!settings.enabled()) {
            return loader.apply(key);
        }
        V cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        long generationBeforeLoad = generation;
        V value = loader.apply(key);
        if (value == null) {
            return null;
        }
        synchronized (publishLock) {
            // the cache may have been disabled or reconfigured while the loader was running
            if (generation == generationBeforeLoad && settings.enabled()) {
                cache.put(key, value);
            }
        }
        return value;
    }

    public void invalidate(K key) {
        synchronized (publishLock) {
            generation++;
            cache.invalidate(key);
        }
    }

    public void clear() {
        synchronized (publishLock) {
            generation++;
            cache.invalidateAll();
        }
    }

    /**
     * Changes the time to live and the maximum size of the cache without losing the entries which are still valid.
     * A shorter time to live also applies to entries which are already cached. A zero or negative value of either
     * argument disables the cache, which also drops all its entries; a later call with positive values enables it
     * again.
     */
    public void reconfigure(Duration ttl, long maxSize) {
        Settings newSettings = new Settings(ttl, maxSize);
        synchronized (publishLock) {
            if (newSettings.enabled()) {
                expirationPolicy.setExpiresAfter(newSettings.ttl());
                evictionPolicy.setMaximum(newSettings.maxSize());
            } else {
                // loads which are still running must not publish into the cache once it is enabled again
                generation++;
                cache.invalidateAll();
            }
            this.settings = newSettings;
        }
    }

    /**
     * Restores the time to live and the maximum size the cache was created with.
     */
    public void resetSettings() {
        reconfigure(initialSettings.ttl(), initialSettings.maxSize());
    }

    public boolean isEnabled() {
        return settings.enabled();
    }

    /**
     * Approximate number of cached entries; entries that were evicted or expired may still be counted until the
     * pending maintenance of the cache runs.
     */
    public long getEstimatedSize() {
        return cache.estimatedSize();
    }

    /**
     * Runs Caffeine's pending maintenance (e.g. size-based eviction) so tests can observe its result.
     */
    void cleanUp() {
        cache.cleanUp();
    }
}

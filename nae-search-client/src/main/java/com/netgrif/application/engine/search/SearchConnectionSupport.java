package com.netgrif.application.engine.search;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ssl.SslBundles;

import javax.net.ssl.SSLContext;
import java.util.List;
import java.util.Optional;

@Slf4j
public class SearchConnectionSupport {

    private final SearchConnectionSettings settings;
    private final SslBundles sslBundles;

    public SearchConnectionSupport(SearchConnectionSettings settings, SslBundles sslBundles) {
        this.settings = settings;
        this.sslBundles = sslBundles;
    }

    public List<String> sanitizedUrls() {
        return settings.getUrl().stream().map(url -> url.contains(":") ? url : url + ":" + settings.getSearchPort()).toList();
    }

    public boolean usesSsl() {
        return hasSslBundle() || settings.isSsl();
    }

    public boolean hasSslBundle() {
        return isNotBlank(settings.getSslBundle());
    }

    public SSLContext createSslContext() {
        if (sslBundles == null) {
            throw new IllegalStateException("SSL bundle '" + settings.getSslBundle() + "' is configured but no SslBundles are available");
        }
        return sslBundles.getBundle(settings.getSslBundle()).createSslContext();
    }

    public boolean hasCredentials() {
        return isNotBlank(settings.getUsername()) && isNotBlank(settings.getPassword());
    }

    public boolean hasIncompleteCredentials() {
        return isNotBlank(settings.getUsername()) != isNotBlank(settings.getPassword());
    }

    public boolean hasToken() {
        return isNotBlank(settings.getToken());
    }

    public long connectionTimeoutMillis(long defaultMillis) {
        return settings.getConnectionTimeout() > 0 ? settings.getConnectionTimeout() : defaultMillis;
    }

    public long socketTimeoutMillis(long defaultMillis) {
        return settings.getSocketTimeout() > 0 ? settings.getSocketTimeout() : defaultMillis;
    }

    public Optional<String> proxy() {
        if (!settings.isUseProxy()) {
            return Optional.empty();
        }
        if (!isNotBlank(settings.getProxyString())) {
            log.warn("Search proxy is enabled but proxyString is blank; ignoring proxy configuration.");
            return Optional.empty();
        }
        return Optional.of(settings.getProxyString());
    }

    private boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }
}

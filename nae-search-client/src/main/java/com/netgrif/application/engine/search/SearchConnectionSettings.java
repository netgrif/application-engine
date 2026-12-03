package com.netgrif.application.engine.search;

import java.util.List;
import java.util.concurrent.TimeUnit;

public interface SearchConnectionSettings {

    List<String> getUrl();

    int getSearchPort();

    boolean isSsl();

    String getUsername();

    String getPassword();

    String getToken();

    long getConnectionTimeout();

    long getSocketTimeout();

    int getMaxConnections();

    int getDefaultMaxConnectionsPerHost();

    int getIoThreadCount();

    long getConnectionTtl();

    TimeUnit getConnectionTtlUnit();

    boolean isUseProxy();

    String getProxyString();

    boolean isUseGenericJsonMediaType();

    String getSslBundle();

    boolean isVerifyServer();
}

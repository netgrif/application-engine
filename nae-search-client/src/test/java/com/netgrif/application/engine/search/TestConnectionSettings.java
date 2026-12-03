package com.netgrif.application.engine.search;

import lombok.Data;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Data
public class TestConnectionSettings implements SearchConnectionSettings {

    private List<String> url = List.of("localhost");
    private int searchPort = 9200;
    private boolean ssl;
    private String username;
    private String password;
    private String token;
    private long connectionTimeout = 1000;
    private long socketTimeout = 30000;
    private int maxConnections = 30;
    private int defaultMaxConnectionsPerHost = 10;
    private int ioThreadCount;
    private long connectionTtl;
    private TimeUnit connectionTtlUnit;
    private boolean useProxy;
    private String proxyString;
    private boolean useGenericJsonMediaType = true;
    private String sslBundle;
    private boolean verifyServer = true;
}

package com.example.crmsync.config;

import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfig {

    /** Explicit timeouts: a slow CRM must never hang the outbox relay. */
    @Bean
    RestClient crmRestClient(RestClient.Builder builder, SyncProperties props) {
        var settings = ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(props.crm().connectTimeout())
                .withReadTimeout(props.crm().readTimeout());
        return builder
                .baseUrl(props.crm().baseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + props.crm().apiToken())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .build();
    }
}

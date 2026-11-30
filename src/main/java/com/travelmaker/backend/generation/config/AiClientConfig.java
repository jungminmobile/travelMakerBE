package com.travelmaker.backend.generation.config;

import com.travelmaker.backend.generation.client.AiAuthTokenProvider;
import com.travelmaker.backend.generation.client.GoogleIdTokenProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/**
 * AI 서버 HTTP 통신용 {@link RestClient} 설정.
 */
@Configuration
@EnableConfigurationProperties(AiServerProperties.class)
public class AiClientConfig {

    @Bean
    public AiAuthTokenProvider aiAuthTokenProvider(AiServerProperties properties) {
        if (properties.getAuthMode() == AiServerProperties.AuthMode.GOOGLE_ID_TOKEN) {
            String audience = (properties.getIdTokenAudience() != null && !properties.getIdTokenAudience().isBlank())
                    ? properties.getIdTokenAudience()
                    : properties.getBaseUrl();
            return new GoogleIdTokenProvider(audience);
        }
        return AiAuthTokenProvider.noop();
    }

    @Bean(name = "aiRestClient")
    public RestClient aiRestClient(AiServerProperties properties, AiAuthTokenProvider authTokenProvider) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getConnectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.getReadTimeout());

        return RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory)
                .requestInterceptor((request, body, execution) -> {
                    authTokenProvider.getBearerToken()
                            .ifPresent(token -> request.getHeaders().setBearerAuth(token));
                    return execution.execute(request, body);
                })
                .build();
    }
}

package org.sunbird.serve.hub.registry;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.sunbird.serve.hub.common.CorrelationIdFilter;

@Configuration
public class RegistryClientConfig {

    private static final Duration RETRY_DELAY = Duration.ofMillis(200);

    @Bean
    public RegistryClient registryClient(RegistryProperties props, ObjectMapper applicationMapper) {
        return new RegistryClient(buildRestClient(props, applicationMapper), props.readAttempts(), RETRY_DELAY);
    }

    /**
     * Fails startup on any ambiguous authentication setting, so that a configuration mistake can
     * never silently turn into unauthenticated Registry access.
     */
    static RegistryProperties.Auth requireConsistentAuth(RegistryProperties.Auth auth) {
        if (auth == null || auth.mode() == null) {
            throw new IllegalStateException("serve.hub.registry.auth.mode must be set to UNAUTHENTICATED or BEARER");
        }
        boolean hasToken = StringUtils.hasText(auth.token());
        if (auth.mode() == RegistryProperties.AuthMode.BEARER) {
            if (!hasToken) {
                throw new IllegalStateException(
                        "serve.hub.registry.auth.mode is BEARER but serve.hub.registry.auth.token is empty");
            }
            if (!auth.token().matches("^[\\x21-\\x7E]+$")) {
                throw new IllegalStateException(
                        "serve.hub.registry.auth.token contains whitespace or control characters");
            }
        } else if (hasToken) {
            throw new IllegalStateException(
                    "serve.hub.registry.auth.token is set but auth.mode is UNAUTHENTICATED; set mode to BEARER "
                            + "or remove the token");
        }
        return auth;
    }

    public static RestClient buildRestClient(RegistryProperties props, ObjectMapper applicationMapper) {
        RegistryProperties.Auth auth = requireConsistentAuth(props.auth());

        // HTTP/1.1 only: Sunbird RC does not need h2c upgrade and some proxies reject it.
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(props.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(props.readTimeout());

        // Sunbird RC rejects explicit nulls, so omit them when serialising requests.
        ObjectMapper registryMapper = applicationMapper.copy()
                .setSerializationInclusion(JsonInclude.Include.NON_NULL);

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(props.baseUrl())
                .requestFactory(requestFactory)
                .messageConverters(converters -> {
                    converters.clear();
                    converters.add(new MappingJackson2HttpMessageConverter(registryMapper));
                })
                .requestInterceptor((request, body, execution) -> {
                    String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
                    if (correlationId != null) {
                        request.getHeaders().set(CorrelationIdFilter.HEADER, correlationId);
                    }
                    return execution.execute(request, body);
                })
                .defaultStatusHandler(status -> status.isError(), (request, response) -> {
                    throw RegistryClient.fromStatus(response.getStatusCode());
                });
        if (auth.mode() == RegistryProperties.AuthMode.BEARER) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + auth.token());
        }
        return builder.build();
    }
}

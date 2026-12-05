package com.campuswatch.framework.web.config;

import com.campuswatch.framework.web.error.GlobalExceptionHandler;
import com.campuswatch.framework.web.json.JsonCodec;
import com.campuswatch.framework.web.security.BearerSessionFilter;
import com.campuswatch.framework.web.security.CurrentActorArgumentResolver;
import com.campuswatch.framework.web.security.SessionAuthenticator;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.ObjectMapper;

/**
 * Auto-configuration for trace IDs, global error envelopes, UTC clock, and Bearer session security.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class WebFrameworkAutoConfiguration implements WebMvcConfigurer {

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock campusWatchClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean
    public GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    @Bean
    @ConditionalOnMissingBean
    public JsonCodec jsonCodec(ObjectProvider<ObjectMapper> objectMapperProvider) {
        ObjectMapper mapper = objectMapperProvider.getIfAvailable(ObjectMapper::new);
        return new JsonCodec(mapper);
    }

    @Bean
    @ConditionalOnMissingBean(name = "traceIdFilterRegistration")
    public FilterRegistrationBean<TraceIdFilter> traceIdFilterRegistration() {
        FilterRegistrationBean<TraceIdFilter> registration =
                new FilterRegistrationBean<>(new TraceIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    @Bean
    @ConditionalOnMissingBean(name = "bearerSessionFilterRegistration")
    public FilterRegistrationBean<BearerSessionFilter> bearerSessionFilterRegistration(
            ObjectProvider<SessionAuthenticator> sessionAuthenticatorProvider) {
        FilterRegistrationBean<BearerSessionFilter> registration =
                new FilterRegistrationBean<>(new BearerSessionFilter(sessionAuthenticatorProvider));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        return registration;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new CurrentActorArgumentResolver());
    }
}

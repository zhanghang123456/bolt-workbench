package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.common.trace.TraceIdFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.server.WebFilter;

@Configuration
public class RequestTracingConfig {

    @Bean
    public TraceIdFilter traceIdFilter() {
        return new TraceIdFilter();
    }

    @Bean
    public WebFilter orderedTraceIdWebFilter(TraceIdFilter traceIdFilter) {
        return new OrderedTraceWebFilter(traceIdFilter);
    }

    private record OrderedTraceWebFilter(TraceIdFilter delegate) implements WebFilter, Ordered {

        @Override
        public reactor.core.publisher.Mono<Void> filter(
                org.springframework.web.server.ServerWebExchange exchange,
                org.springframework.web.server.WebFilterChain chain) {
            return delegate.filter(exchange, chain);
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }
    }
}

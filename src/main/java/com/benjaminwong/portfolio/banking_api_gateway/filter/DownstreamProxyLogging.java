package com.benjaminwong.portfolio.banking_api_gateway.filter;

import com.benjaminwong.portfolio.common.logging.DownstreamLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClientResponse;

import java.net.URI;

import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.*;

@Component
@ConditionalOnProperty(name = "banking.logging.downstream.enabled", havingValue = "true", matchIfMissing = true)
public final class DownstreamProxyLogging implements GlobalFilter, Ordered {
    private final String logger;

    public DownstreamProxyLogging(@Value("${banking.logging.downstream.gateway-logger}") String logger) {
        this.logger = logger;
    }

    @Override public int getOrder() { return Ordered.LOWEST_PRECEDENCE - 1; }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        URI uri = exchange.getAttribute(GATEWAY_REQUEST_URL_ATTR);
        Route route = exchange.getAttribute(GATEWAY_ROUTE_ATTR);
        if (uri == null || route == null || isAlreadyRouted(exchange)
                || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
            return chain.filter(exchange);
        }
        return Mono.defer(() -> {
            long start = System.nanoTime();
            return Mono.defer(() -> chain.filter(exchange))
                    .doOnSuccess(ignored -> completed(exchange, route, null, false, start))
                    .doOnError(error -> completed(exchange, route, error, false, start))
                    .doOnCancel(() -> completed(exchange, route, null, true, start));
        });
    }

    private void completed(ServerWebExchange exchange, Route route, Throwable failure, boolean cancelled, long start) {
        HttpClientResponse upstream = exchange.getAttribute(CLIENT_RESPONSE_ATTR);
        DownstreamLog.completed(logger, route.getId(), exchange.getRequest().getMethod().name(), route.getId(),
                upstream == null || failure != null || cancelled ? null : upstream.status().code(),
                failure, cancelled, start);
    }
}

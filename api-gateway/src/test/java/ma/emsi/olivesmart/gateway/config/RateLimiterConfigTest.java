package ma.emsi.olivesmart.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import java.net.InetSocketAddress;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimiterConfigTest {

    private final KeyResolver resolver = new RateLimiterConfig().userOrIpKeyResolver();

    @Test
    void resolvesAuthenticatedPrincipalName() {
        Principal principal = () -> "agronomist1";
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/farms"))
                .mutate().principal(reactor.core.publisher.Mono.just(principal)).build();

        assertEquals("user:agronomist1", resolver.resolve(exchange).block());
    }

    @Test
    void fallsBackToClientIpOrUnknown() {
        MockServerWebExchange withIp = MockServerWebExchange.from(
                MockServerHttpRequest.get("/actuator/health").remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
        );
        assertEquals("ip:127.0.0.1", resolver.resolve(withIp).block());

        MockServerWebExchange withoutIp = MockServerWebExchange.from(
                MockServerHttpRequest.get("/actuator/health")
        );
        assertEquals("ip:unknown", resolver.resolve(withoutIp).block());
    }
}

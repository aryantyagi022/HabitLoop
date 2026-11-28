package com.habitloop.common.client;

import com.habitloop.common.web.CorrelationIdFilter;
import org.slf4j.MDC;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import com.habitloop.common.security.AuthUser;

import java.io.IOException;

public class ForwardAuthInterceptor implements ClientHttpRequestInterceptor {
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUser user) {
            request.getHeaders().setBearerAuth(user.token());
        }
        String requestId = MDC.get("requestId");
        if (requestId != null) {
            request.getHeaders().set(CorrelationIdFilter.HEADER, requestId);
        }
        return execution.execute(request, body);
    }
}

package com.example.platform.internal;

import com.example.platform.web.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Guards /internal/** (service-to-service calls). The caller must send the shared
 * BANKING_INTERNAL_TOKEN in X-Internal-Token. If this service has no token configured, every
 * internal call is refused: it fails closed. The gateway and load balancer never route
 * /internal/** at all; this is the second lock on the same door.
 */
@Component
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Internal-Token";
    public static final String PATH_PREFIX = "/internal/";

    private final byte[] expected;
    private final ObjectMapper json;

    public InternalTokenFilter(@Value("${banking.internal.token:}") String token, ObjectMapper json) {
        this.expected = token.length() >= 32 ? token.getBytes(StandardCharsets.UTF_8) : null;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var sent = request.getHeader(HEADER);
        // MessageDigest.isEqual takes the same time however many characters match
        if (expected != null && sent != null && MessageDigest.isEqual(expected, sent.getBytes(StandardCharsets.UTF_8))) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(),
                new ErrorResponse("UNAUTHORIZED", "Internal endpoint: missing or wrong " + HEADER, null));
    }
}

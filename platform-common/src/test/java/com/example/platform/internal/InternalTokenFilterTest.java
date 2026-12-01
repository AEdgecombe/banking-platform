package com.example.platform.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class InternalTokenFilterTest {

    private static final String TOKEN = "internal-token-that-is-at-least-32-chars";

    @Test
    void rightTokenPasses() throws Exception {
        var response = run(new InternalTokenFilter(TOKEN, new ObjectMapper()), "/internal/events", TOKEN);

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void wrongOrMissingTokenIs401() throws Exception {
        var filter = new InternalTokenFilter(TOKEN, new ObjectMapper());

        assertThat(run(filter, "/internal/events", "wrong").getStatus()).isEqualTo(401);
        assertThat(run(filter, "/internal/events", null).getStatus()).isEqualTo(401);
    }

    @Test
    void noTokenConfiguredRefusesEverything() throws Exception {
        var filter = new InternalTokenFilter("", new ObjectMapper());

        assertThat(run(filter, "/internal/events", "").getStatus()).isEqualTo(401);
    }

    @Test
    void otherPathsAreNotTouched() throws Exception {
        var filter = new InternalTokenFilter("", new ObjectMapper());

        assertThat(run(filter, "/api/accounts", null).getStatus()).isEqualTo(200);
    }

    private static MockHttpServletResponse run(InternalTokenFilter filter, String path, String token) throws Exception {
        var request = new MockHttpServletRequest("POST", path);
        request.setRequestURI(path);
        if (token != null) {
            request.addHeader(InternalTokenFilter.HEADER, token);
        }
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}

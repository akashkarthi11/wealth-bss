package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.ServletException;

class MovieFileFilterTest {

	private static final String UI = "https://ui.example";
	private final MovieFileFilter filter = new MovieFileFilter(UI);

	private MockHttpServletResponse run(String method, String path, String origin, boolean tunnel, MockFilterChain chain) throws ServletException, IOException {
		MockHttpServletRequest request = new MockHttpServletRequest(method, path);
		if (origin != null) {
			request.addHeader("Origin", origin);
		}
		if (tunnel) {
			request.addHeader("Cf-Ray", "abc");
		}
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, chain);
		return response;
	}

	@Test
	void aTunnelRequestToAnythingButMovieFilesIsA404() throws Exception {
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = run("POST", "/wealth-service/api/v1/customers/users/login", null, true, chain);
		assertEquals(404, response.getStatus());
		assertNull(chain.getRequest());
	}

	@Test
	void aLocalRequestToAnythingPassesThrough() throws Exception {
		MockFilterChain chain = new MockFilterChain();
		run("POST", "/wealth-service/api/v1/movies/list", null, false, chain);
		assertEquals("/wealth-service/api/v1/movies/list", ((MockHttpServletRequest) chain.getRequest()).getRequestURI());
	}

	@Test
	void movieFilesAnswerThePreflightOnlyForTheAppOrigin() throws Exception {
		MockHttpServletResponse ok = run("OPTIONS", "/wealth-service/api/v1/movie-files/x/chunk", UI, true, new MockFilterChain());
		assertEquals(204, ok.getStatus());
		assertEquals(UI, ok.getHeader("Access-Control-Allow-Origin"));
		assertEquals("GET, PUT, OPTIONS", ok.getHeader("Access-Control-Allow-Methods"));
		MockHttpServletResponse other = run("OPTIONS", "/wealth-service/api/v1/movie-files/x/chunk", "https://evil.example", true, new MockFilterChain());
		assertEquals(403, other.getStatus());
		assertNull(other.getHeader("Access-Control-Allow-Origin"));
	}

	@Test
	void movieFileCallsFromTheTunnelPassWithTheCorsHeader() throws Exception {
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = run("GET", "/wealth-service/api/v1/movie-files/x/stream", UI, true, chain);
		assertEquals(UI, response.getHeader("Access-Control-Allow-Origin"));
		assertEquals(true, chain.getRequest() != null);
	}
}

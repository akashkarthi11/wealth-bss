package com.wealth.bss.config;

import java.io.IOException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.wealth.bss.constants.WealthServiceConstants;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// Guards the movie address. A request that came in through the tunnel (it carries Cloudflare's Cf-Ray header) may reach only the movie file paths; anything else is a 404, so the rest of the BSS stays private.
// The movie file paths answer the browser's cross-origin calls from the Wealth app address only.
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MovieFileFilter extends OncePerRequestFilter {

	private final String allowedOrigin;

	public MovieFileFilter(@Value("${wealth.movies.ui-origin:https://wealthapp-pro.vercel.app}") String allowedOrigin) {
		this.allowedOrigin = allowedOrigin;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
		String path = request.getRequestURI();
		boolean movieFile = path != null && (path.equals(WealthServiceConstants.MOVIE_FILE_BASE) || path.startsWith(WealthServiceConstants.MOVIE_FILE_BASE + "/"));
		if (!movieFile) {
			if (request.getHeader("Cf-Ray") != null) {
				response.sendError(HttpServletResponse.SC_NOT_FOUND);
				return;
			}
			chain.doFilter(request, response);
			return;
		}
		String origin = request.getHeader("Origin");
		if (origin != null && origin.equals(allowedOrigin)) {
			response.setHeader("Access-Control-Allow-Origin", origin);
			response.setHeader("Vary", "Origin");
			response.setHeader("Access-Control-Expose-Headers", "Content-Range, Accept-Ranges, Content-Length, Content-Disposition");
		}
		if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
			if (origin != null && origin.equals(allowedOrigin)) {
				response.setHeader("Access-Control-Allow-Methods", "GET, PUT, OPTIONS");
				response.setHeader("Access-Control-Allow-Headers", "Range, Content-Type");
				response.setHeader("Access-Control-Max-Age", "600");
				response.setStatus(HttpServletResponse.SC_NO_CONTENT);
			} else {
				response.setStatus(HttpServletResponse.SC_FORBIDDEN);
			}
			return;
		}
		chain.doFilter(request, response);
	}
}

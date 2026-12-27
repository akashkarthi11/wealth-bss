package com.wealth.bss.contract;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.blog.BlogPostDto;
import com.wealth.common.model.dto.blog.BlogPostRequestDto;

// The blog inside the app, for admins only (the service checks the caller's role).
@RequestMapping(WealthServiceConstants.BLOG_BASE)
public interface IfBlogPostServiceContract {

	@PostMapping(WealthServiceConstants.BLOG_VIEW)
	ResponseEntity<ApiResponse<List<BlogPostDto>, Void>> view() throws KarthiException;

	@PostMapping(WealthServiceConstants.BLOG_POST)
	ResponseEntity<ApiResponse<BlogPostDto, Void>> post(@RequestBody BlogPostRequestDto request) throws KarthiException;
}

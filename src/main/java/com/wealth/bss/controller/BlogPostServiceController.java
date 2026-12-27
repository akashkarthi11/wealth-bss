package com.wealth.bss.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfBlogPostServiceContract;
import com.wealth.bss.serviceinterface.IfBlogPostService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.blog.BlogPostDto;
import com.wealth.common.model.dto.blog.BlogPostRequestDto;

@RestController
public class BlogPostServiceController implements IfBlogPostServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(BlogPostServiceController.class);

	private final IfBlogPostService blogPostService;
	private final ApiResponseTemplate responseTemplate;

	public BlogPostServiceController(IfBlogPostService blogPostService, ApiResponseTemplate responseTemplate) {
		this.blogPostService = blogPostService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<List<BlogPostDto>, Void>> view() throws KarthiException {
		LOGGER.info("Entering Blog view");
		return responseTemplate.apires(blogPostService.view(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<BlogPostDto, Void>> post(BlogPostRequestDto request) throws KarthiException {
		LOGGER.info("Entering Blog post");
		return responseTemplate.apires(blogPostService.post(request), BaseError.Success);
	}
}

package com.wealth.bss.serviceinterface;

import java.util.List;

import com.wealth.common.model.dto.blog.BlogPostDto;
import com.wealth.common.model.dto.blog.BlogPostRequestDto;

// The Rupee Basics blog inside the app: online posts and scheduled ones. Reading only; posts are written and scheduled from the owner's laptop.
public interface IfBlogPostService {

	// Every post without its text, newest first. Admin only.
	List<BlogPostDto> view();

	// One post with its text. Admin only.
	BlogPostDto post(BlogPostRequestDto request);
}

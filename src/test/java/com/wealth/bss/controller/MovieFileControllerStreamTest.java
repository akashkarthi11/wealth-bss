package com.wealth.bss.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.config.MovieTicketSigner;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfMovieUploadService;
import com.wealth.common.generic.ApiResponseTemplate;

// Runs real requests through the controller, so a missing body writer shows up here and not on the server.
class MovieFileControllerStreamTest {

	private static final String ID = "f727af2f-3fe7-4da2-9478-383fc512cd62";
	private static final String URL = WealthServiceConstants.MOVIE_FILE_BASE + "/" + ID + "/stream";
	private final byte[] bytes = new byte[300];
	private MockMvc mvc;

	@TempDir
	Path dir;

	@BeforeEach
	void setUp() throws Exception {
		for (int i = 0; i < bytes.length; i++) {
			bytes[i] = (byte) i;
		}
		Files.createDirectories(dir.resolve(ID));
		Files.write(dir.resolve(ID).resolve("movie"), bytes);
		MovieTicketSigner signer = mock(MovieTicketSigner.class);
		when(signer.verify("good")).thenReturn(new MovieTicketSigner.Ticket(WealthServiceConstants.MOVIE_SCOPE_WATCH, ID, "u", Long.MAX_VALUE));
		IfWealthMovieDao dao = mock(IfWealthMovieDao.class);
		WealthMovieEntity movie = new WealthMovieEntity();
		movie.setStatus(WealthServiceConstants.MOVIE_STATUS_READY);
		movie.setContentType("video/mp4");
		when(dao.findById(ID)).thenReturn(movie);
		MovieFileController controller = new MovieFileController(signer, mock(IfMovieUploadService.class), dao, new ApiResponseTemplate(), dir.toString());
		mvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	private MvcResult run(String range) throws Exception {
		var request = get(URL).param("t", "good");
		if (range != null) {
			request = request.header("Range", range);
		}
		MvcResult started = mvc.perform(request).andReturn();
		if (started.getResolvedException() != null) {
			throw new AssertionError("server error: " + started.getResolvedException());
		}
		return started.getRequest().isAsyncStarted() ? mvc.perform(asyncDispatch(started)).andReturn() : started;
	}

	@Test
	void sendsARangeSlice() throws Exception {
		MvcResult result = run("bytes=10-19");
		assertEquals(206, result.getResponse().getStatus());
		assertEquals("bytes 10-19/300", result.getResponse().getHeader("Content-Range"));
		assertEquals("10", result.getResponse().getHeader("Content-Length"));
		assertEquals("video/mp4", result.getResponse().getContentType());
		byte[] expected = new byte[10];
		System.arraycopy(bytes, 10, expected, 0, 10);
		assertArrayEquals(expected, result.getResponse().getContentAsByteArray());
	}

	@Test
	void noRangeSendsTheWholeFile() throws Exception {
		MvcResult result = run(null);
		assertEquals(200, result.getResponse().getStatus());
		assertArrayEquals(bytes, result.getResponse().getContentAsByteArray());
	}

	@Test
	void anImpossibleRangeIs416() throws Exception {
		MvcResult started = mvc.perform(get(URL).param("t", "good").header("Range", "bytes=900-")).andReturn();
		assertEquals(416, started.getResponse().getStatus());
		assertEquals("bytes */300", started.getResponse().getHeader("Content-Range"));
	}
}

package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.utils.generic.RequestHeaderUtil;
import com.wealth.common.model.dto.movie.MovieUploadStartRequestDto;

class MovieUploadServiceImpleTest {

	private static final String ID = "11111111-2222-3333-4444-555555555555";

	private final IfRequestContextService context = mock(IfRequestContextService.class);
	private final IfWealthMovieDao dao = mock(IfWealthMovieDao.class);

	private MovieUploadServiceImple service(Path dir) {
		RequestHeaderUtil.setUserId("aaaaaaaa-0000-0000-0000-000000000001");
		return new MovieUploadServiceImple(context, dao, dir.toString());
	}

	private static WealthMovieEntity movie(long size, long uploaded) {
		WealthMovieEntity movie = new WealthMovieEntity();
		movie.setId(ID);
		movie.setStatus("uploading");
		movie.setSourceType("file");
		movie.setSizeBytes(size);
		movie.setUploadedBytes(uploaded);
		return movie;
	}

	private static MovieUploadStartRequestDto start(String title, String name, long size) {
		MovieUploadStartRequestDto request = new MovieUploadStartRequestDto();
		request.setTitle(title);
		request.setFileName(name);
		request.setSizeBytes(size);
		return request;
	}

	@org.junit.jupiter.api.AfterEach
	void clearTheSignedInUser() {
		com.wealth.common.utils.generic.RequestHeaderUtil.clear();
	}

	@Test
	void startRefusesBadNamesSizesAndASecondUpload(@TempDir Path dir) {
		assertThrows(KarthiException.class, () -> service(dir).start(start("", "a.mp4", 10)));
		assertThrows(KarthiException.class, () -> service(dir).start(start("T", "a.mkv", 10)));
		assertThrows(KarthiException.class, () -> service(dir).start(start("T", "a.mp4", 0)));
		assertThrows(KarthiException.class, () -> service(dir).start(start("T", "a.mp4", 6L * 1024 * 1024 * 1024)));
		when(dao.countUploadingBy("aaaaaaaa-0000-0000-0000-000000000001")).thenReturn(1L);
		assertThrows(KarthiException.class, () -> service(dir).start(start("T", "a.mp4", 10)));
		verify(dao, never()).insertUploading(anyString(), anyString(), anyString(), anyString(), anyLong());
	}

	@Test
	void startRefusesWhenTheQuotaIsFull(@TempDir Path dir) {
		when(dao.usedBytes()).thenReturn(40L * 1024 * 1024 * 1024);
		assertThrows(KarthiException.class, () -> service(dir).start(start("T", "a.mp4", 10)));
	}

	@Test
	void startOpensTheMovieAndItsFolder(@TempDir Path dir) {
		when(dao.insertUploading(any(), eq("Film"), eq("a.MP4"), eq("video/mp4"), eq(10L))).thenReturn(ID);
		when(dao.findById(ID)).thenReturn(movie(10, 0));
		service(dir).start(start(" Film ", "a.MP4", 10));
		assertTrue(Files.isDirectory(dir.resolve(ID)));
		verify(context).requireMenu("movies");
	}

	@Test
	void chunksMustArriveInOrderAndAreWrittenAtTheOffset(@TempDir Path dir) throws IOException {
		Files.createDirectories(dir.resolve(ID));
		when(dao.findById(ID)).thenReturn(movie(10, 0));
		service(dir).chunk(ID, 0, 4, new ByteArrayInputStream("abcd".getBytes()));
		verify(dao).setUploaded(ID, 4);
		when(dao.findById(ID)).thenReturn(movie(10, 4));
		service(dir).chunk(ID, 4, 6, new ByteArrayInputStream("efghij".getBytes()));
		verify(dao).setUploaded(ID, 10);
		assertEquals("abcdefghij", Files.readString(dir.resolve(ID).resolve("movie")));
		assertThrows(KarthiException.class, () -> service(dir).chunk(ID, 4, 7, new ByteArrayInputStream("efghijk".getBytes())));
		assertThrows(KarthiException.class, () -> service(dir).chunk(ID, 10, 1, new ByteArrayInputStream("k".getBytes())));
	}

	@Test
	void chunksMayArriveOutOfOrderAndTheSavedCountIsTheUnbrokenStart(@TempDir Path dir) throws IOException {
		Files.createDirectories(dir.resolve(ID));
		when(dao.findById(ID)).thenReturn(movie(10, 0));
		MovieUploadServiceImple service = service(dir);
		service.chunk(ID, 6, 4, new ByteArrayInputStream("ghij".getBytes()));
		verify(dao, never()).setUploaded(eq(ID), anyLong());
		service.chunk(ID, 0, 3, new ByteArrayInputStream("abc".getBytes()));
		verify(dao).setUploaded(ID, 3);
		service.chunk(ID, 3, 3, new ByteArrayInputStream("def".getBytes()));
		verify(dao).setUploaded(ID, 10);
		service.chunk(ID, 0, 3, new ByteArrayInputStream("abc".getBytes()));
		assertEquals("abcdefghij", Files.readString(dir.resolve(ID).resolve("movie")));
	}

	@Test
	void aDroppedChunkKeepsWhatArrivedAndFails(@TempDir Path dir) throws IOException {
		Files.createDirectories(dir.resolve(ID));
		when(dao.findById(ID)).thenReturn(movie(10, 0));
		assertThrows(KarthiException.class, () -> service(dir).chunk(ID, 0, 6, new ByteArrayInputStream("abc".getBytes())));
		verify(dao).setUploaded(ID, 3);
	}

	@Test
	void completeMarksAnMp4ReadyAndRejectsOtherFiles(@TempDir Path dir) throws IOException {
		Files.createDirectories(dir.resolve(ID));
		byte[] video = new byte[24];
		video[3] = 24;
		System.arraycopy("ftypisom".getBytes(), 0, video, 4, 8);
		Files.write(dir.resolve(ID).resolve("movie"), video);
		when(dao.findById(ID)).thenReturn(movie(24, 24));
		service(dir).complete(ID);
		verify(dao).markReady(eq(ID), any(), any(), any());

		Files.write(dir.resolve(ID).resolve("movie"), new byte[24]);
		service(dir).complete(ID);
		verify(dao).markFailed(eq(ID), eq("The file is not an MP4 or WebM video"));
		assertFalse(Files.exists(dir.resolve(ID)));
	}

	@Test
	void completeNeedsEveryByteAndAdmin(@TempDir Path dir) {
		when(dao.findById(ID)).thenReturn(movie(24, 10));
		assertThrows(KarthiException.class, () -> service(dir).complete(ID));
		doThrow(new KarthiException("no")).when(context).requireMenu("movies");
		assertThrows(KarthiException.class, () -> service(dir).complete(ID));
		assertThrows(KarthiException.class, () -> service(dir).chunk("../x", 0, 1, new ByteArrayInputStream(new byte[1])));
	}
}

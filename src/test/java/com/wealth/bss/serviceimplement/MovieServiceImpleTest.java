package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MovieActionRequestDto;
import com.wealth.common.model.dto.movie.MovieListDto;

class MovieServiceImpleTest {

	private static final String ID = "11111111-2222-3333-4444-555555555555";

	private final IfRequestContextService context = mock(IfRequestContextService.class);
	private final IfWealthMovieDao dao = mock(IfWealthMovieDao.class);

	private MovieServiceImple service(Path dir) {
		return new MovieServiceImple(context, dao, dir.toString());
	}

	private static WealthMovieEntity movie(String status) {
		WealthMovieEntity movie = new WealthMovieEntity();
		movie.setId(ID);
		movie.setTitle("Film");
		movie.setStatus(status);
		movie.setSizeBytes(100);
		return movie;
	}

	private static MovieActionRequestDto request(String action) {
		MovieActionRequestDto request = new MovieActionRequestDto();
		request.setId(ID);
		request.setAction(action);
		return request;
	}

	@Test
	void listChecksAdminAndReturnsRowsAndDisk(@TempDir Path dir) {
		when(dao.findAll()).thenReturn(List.of(movie("ready")));
		when(dao.usedBytes()).thenReturn(100L);
		MovieListDto list = service(dir).list();
		verify(context).requireAdmin();
		assertEquals(1, list.getRows().size());
		assertEquals("Film", list.getRows().get(0).getTitle());
		assertEquals(100L, list.getUsedBytes());
		assertTrue(list.getFreeBytes() > 0);
	}

	@Test
	void nonAdminIsRefusedBeforeAnyRead(@TempDir Path dir) {
		doThrow(new KarthiException("no")).when(context).requireAdmin();
		assertThrows(KarthiException.class, () -> service(dir).list());
		assertThrows(KarthiException.class, () -> service(dir).act(request("archive")));
		verify(dao, never()).findAll();
		verify(dao, never()).findById(ID);
	}

	@Test
	void archiveAndRestoreUseTheDao(@TempDir Path dir) {
		when(dao.findById(ID)).thenReturn(movie("ready"));
		when(dao.archive(ID)).thenReturn(true);
		service(dir).act(request("archive"));
		verify(dao).archive(ID);
		when(dao.restore(ID)).thenReturn(true);
		service(dir).act(request("restore"));
		verify(dao).restore(ID);
	}

	@Test
	void wrongStateOrUnknownActionOrBadIdIsRefused(@TempDir Path dir) {
		when(dao.findById(ID)).thenReturn(movie("uploading"));
		when(dao.archive(ID)).thenReturn(false);
		assertThrows(KarthiException.class, () -> service(dir).act(request("archive")));
		assertThrows(KarthiException.class, () -> service(dir).act(request("explode")));
		MovieActionRequestDto bad = request("delete");
		bad.setId("../../etc");
		assertThrows(KarthiException.class, () -> service(dir).act(bad));
		when(dao.findById(ID)).thenReturn(null);
		assertThrows(KarthiException.class, () -> service(dir).act(request("delete")));
	}

	@Test
	void deleteMarksTheRowAndRemovesOnlyThatFolder(@TempDir Path dir) throws IOException {
		Path folder = Files.createDirectories(dir.resolve(ID));
		Files.writeString(folder.resolve("movie.mp4"), "x");
		Path other = Files.createDirectories(dir.resolve("keep"));
		Files.writeString(other.resolve("movie.mp4"), "y");
		when(dao.findById(ID)).thenReturn(movie("archived"));
		when(dao.markDeleted(ID)).thenReturn(true);
		service(dir).act(request("delete"));
		assertFalse(Files.exists(folder));
		assertTrue(Files.exists(other.resolve("movie.mp4")));
	}

	@Test
	void deleteOfAMovieInTheWrongStateKeepsTheFile(@TempDir Path dir) throws IOException {
		Path folder = Files.createDirectories(dir.resolve(ID));
		Files.writeString(folder.resolve("movie.mp4"), "x");
		when(dao.findById(ID)).thenReturn(movie("uploading"));
		when(dao.markDeleted(ID)).thenReturn(false);
		assertThrows(KarthiException.class, () -> service(dir).act(request("delete")));
		assertTrue(Files.exists(folder.resolve("movie.mp4")));
	}
}

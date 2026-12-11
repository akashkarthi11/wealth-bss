package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.config.MovieTicketSigner;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MovieTicketDto;
import com.wealth.common.model.dto.movie.MovieTicketRequestDto;

class MovieAccessServiceImpleTest {

	private static final String ID = "11111111-2222-3333-4444-555555555555";

	private final IfRequestContextService context = mock(IfRequestContextService.class);
	private final IfWealthMovieDao dao = mock(IfWealthMovieDao.class);
	private final MovieTicketSigner signer = new MovieTicketSigner("key");

	private MovieAccessServiceImple service(Path dir) {
		return new MovieAccessServiceImple(context, dao, signer, dir.resolve(".address").toString());
	}

	private static WealthMovieEntity movie(String status) {
		WealthMovieEntity movie = new WealthMovieEntity();
		movie.setId(ID);
		movie.setStatus(status);
		return movie;
	}

	private static MovieTicketRequestDto request(String scope) {
		MovieTicketRequestDto request = new MovieTicketRequestDto();
		request.setId(ID);
		request.setScope(scope);
		return request;
	}

	@Test
	void anAdminGetsAnUploadTicketOnlyWhileUploading(@TempDir Path dir) throws Exception {
		Files.writeString(dir.resolve(".address"), "https://abc.example/\n");
		when(dao.findById(ID)).thenReturn(movie("uploading"));
		MovieTicketDto ticket = service(dir).ticket(request("upload"));
		assertNotNull(signer.verify(ticket.getTicket()));
		assertEquals("https://abc.example", ticket.getBaseUrl());
		when(dao.findById(ID)).thenReturn(movie("ready"));
		assertThrows(KarthiException.class, () -> service(dir).ticket(request("upload")));
	}

	@Test
	void aNonAdminCannotGetAnUploadTicket(@TempDir Path dir) {
		when(dao.findById(ID)).thenReturn(movie("uploading"));
		doThrow(new KarthiException("no")).when(context).requireAdmin();
		assertThrows(KarthiException.class, () -> service(dir).ticket(request("upload")));
	}

	@Test
	void watchNeedsAReadyMovieAndAdminOrPartyMembership(@TempDir Path dir) {
		when(dao.findById(ID)).thenReturn(movie("ready"));
		assertEquals("", service(dir).ticket(request("watch")).getBaseUrl());
		doThrow(new KarthiException("no")).when(context).requireAdmin();
		assertThrows(KarthiException.class, () -> service(dir).ticket(request("watch")));
		when(dao.isPartyMember(ID, null)).thenReturn(true);
		assertNotNull(service(dir).ticket(request("watch")).getTicket());
		when(dao.findById(ID)).thenReturn(movie("archived"));
		assertThrows(KarthiException.class, () -> service(dir).ticket(request("watch")));
	}

	@Test
	void badInputIsRefused(@TempDir Path dir) {
		assertThrows(KarthiException.class, () -> service(dir).ticket(null));
		assertThrows(KarthiException.class, () -> service(dir).ticket(request("explode")));
		MovieTicketRequestDto bad = request("watch");
		bad.setId("../x");
		assertThrows(KarthiException.class, () -> service(dir).ticket(bad));
		when(dao.findById(ID)).thenReturn(null);
		assertThrows(KarthiException.class, () -> service(dir).ticket(request("watch")));
	}
}

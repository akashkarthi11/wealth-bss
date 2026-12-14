package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;
import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MovieLinkRequestDto;

class MovieLinkServiceImpleTest {

	private static final String ID = "11111111-2222-3333-4444-555555555555";

	private final IfRequestContextService context = mock(IfRequestContextService.class);
	private final IfWealthMovieDao dao = mock(IfWealthMovieDao.class);

	private static byte[] mp4() {
		byte[] video = new byte[24];
		video[3] = 24;
		System.arraycopy("ftypisom".getBytes(), 0, video, 4, 8);
		return video;
	}

	private static MovieLinkRequestDto request(String title, String url) {
		MovieLinkRequestDto request = new MovieLinkRequestDto();
		request.setTitle(title);
		request.setUrl(url);
		return request;
	}

	@Test
	void youtubeLinksGiveTheirVideoIdAndOthersGiveNone() {
		for (String url : new String[] { "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "https://youtu.be/dQw4w9WgXcQ?t=5", "https://m.youtube.com/watch?feature=x&v=dQw4w9WgXcQ",
				"https://www.youtube.com/shorts/dQw4w9WgXcQ", "https://www.youtube.com/embed/dQw4w9WgXcQ", "https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ" }) {
			assertEquals("dQw4w9WgXcQ", MovieLinkServiceImple.youtubeId(URI.create(url)), url);
		}
		for (String url : new String[] { "https://www.youtube.com/watch?v=short", "https://www.youtube.com/", "https://evil-youtube.com/watch?v=dQw4w9WgXcQ", "https://example.com/watch?v=dQw4w9WgXcQ" }) {
			assertEquals(null, MovieLinkServiceImple.youtubeId(URI.create(url)), url);
		}
	}

	@Test
	void internalAddressesAreRecognised() throws Exception {
		for (String ip : new String[] { "127.0.0.1", "10.1.2.3", "172.16.0.5", "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "224.0.0.1", "::1", "fe80::1", "fd00::1" }) {
			assertTrue(MovieLinkServiceImple.isInternal(InetAddress.getByName(ip)), ip);
		}
		for (String ip : new String[] { "8.8.8.8", "1.1.1.1", "2606:4700:4700::1111" }) {
			assertFalse(MovieLinkServiceImple.isInternal(InetAddress.getByName(ip)), ip);
		}
	}

	@Test
	void startRefusesBadOrInternalLinks(@TempDir Path dir) {
		MovieLinkServiceImple service = new MovieLinkServiceImple(context, dao, dir.toString());
		for (String url : new String[] { "", "ftp://example.com/a.mp4", "file:///etc/passwd", "http://127.0.0.1/a.mp4", "http://10.0.0.5/a.mp4", "http://169.254.169.254/latest/meta-data",
				"http://user:pw@8.8.8.8/a.mp4", "http://[::1]/a.mp4", "not a url" }) {
			assertThrows(KarthiException.class, () -> service.start(request("Film", url)), url);
		}
		assertThrows(KarthiException.class, () -> service.start(request(" ", "http://8.8.8.8/a.mp4")));
		verify(dao, never()).insertLink(anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void downloadsAFileFollowsARedirectAndMarksItReady(@TempDir Path dir) throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/start", exchange -> {
			exchange.getResponseHeaders().add("Location", "/file.mp4");
			exchange.sendResponseHeaders(302, -1);
			exchange.close();
		});
		server.createContext("/file.mp4", exchange -> {
			exchange.sendResponseHeaders(200, mp4().length);
			exchange.getResponseBody().write(mp4());
			exchange.close();
		});
		server.start();
		try {
			Files.createDirectories(dir.resolve(ID));
			MovieLinkServiceImple service = new MovieLinkServiceImple(context, dao, dir.toString(), true);
			service.download(ID, URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/start"));
			verify(dao).setSize(ID, 24, 24);
			verify(dao).markReady(eq(ID), any(), any(), any());
			assertEquals(24, Files.size(dir.resolve(ID).resolve("movie")));
		} finally {
			server.stop(0);
		}
	}

	@Test
	void aNotFoundAnswerFailsTheMovieAndFreesTheFolder(@TempDir Path dir) throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			exchange.sendResponseHeaders(404, -1);
			exchange.close();
		});
		server.start();
		try {
			Files.createDirectories(dir.resolve(ID));
			new MovieLinkServiceImple(context, dao, dir.toString(), true).download(ID, URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/a.mp4"));
			verify(dao).markFailed(eq(ID), contains("HTTP 404"));
			assertFalse(Files.exists(dir.resolve(ID)));
		} finally {
			server.stop(0);
		}
	}

	@Test
	void aFileThatIsNotAVideoFailsWithAReason(@TempDir Path dir) throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		byte[] page = "<html>sign in first</html>".getBytes();
		server.createContext("/", exchange -> {
			exchange.sendResponseHeaders(200, page.length);
			exchange.getResponseBody().write(page);
			exchange.close();
		});
		server.start();
		try {
			Files.createDirectories(dir.resolve(ID));
			new MovieLinkServiceImple(context, dao, dir.toString(), true).download(ID, URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/a.mp4"));
			verify(dao).markFailed(ID, "The file is not an MP4 or WebM video");
			assertFalse(Files.exists(dir.resolve(ID)));
		} finally {
			server.stop(0);
		}
	}

	@Test
	void anInternalHopOfARedirectIsRefused(@TempDir Path dir) throws IOException {
		Files.createDirectories(dir.resolve(ID));
		MovieLinkServiceImple service = new MovieLinkServiceImple(context, dao, dir.toString());
		service.download(ID, URI.create("http://127.0.0.1:9/a.mp4"));
		verify(dao).markFailed(ID, "The link address is not allowed");
	}
}

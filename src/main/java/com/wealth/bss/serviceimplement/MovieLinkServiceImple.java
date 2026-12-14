package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfMovieLinkService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.movie.MovieDto;
import com.wealth.common.model.dto.movie.MovieLinkRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class MovieLinkServiceImple implements IfMovieLinkService {

	private static final KarthiLogger LOGGER = new KarthiLogger(MovieLinkServiceImple.class);
	private static final int MAX_REDIRECTS = 5;
	private static final int BUFFER = 1024 * 1024;
	private static final long TICK_BYTES = 8L * 1024 * 1024;

	private final IfRequestContextService requestContextService;
	private final IfWealthMovieDao movieDao;
	private final Path movieDir;
	private final boolean allowPrivateHosts;
	private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "movie-link");
		thread.setDaemon(true);
		return thread;
	});
	private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(15)).build();

	@Autowired
	public MovieLinkServiceImple(IfRequestContextService requestContextService, IfWealthMovieDao movieDao, @Value("${wealth.movies.dir:/opt/wealth/movies}") String movieDir) {
		this(requestContextService, movieDao, movieDir, false);
	}

	// Tests only: allowPrivateHosts lets the download reach a server on this machine.
	MovieLinkServiceImple(IfRequestContextService requestContextService, IfWealthMovieDao movieDao, String movieDir, boolean allowPrivateHosts) {
		this.requestContextService = requestContextService;
		this.movieDao = movieDao;
		this.movieDir = Path.of(movieDir);
		this.allowPrivateHosts = allowPrivateHosts;
	}

	@Override
	public MovieDto start(MovieLinkRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_MOVIES);
		if (request == null || request.getTitle() == null || request.getUrl() == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String title = request.getTitle().trim();
		URI uri = parse(request.getUrl().trim());
		if (title.isEmpty() || title.length() > 200 || uri == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String video = youtubeId(uri);
		if (video != null) {
			String added = movieDao.insertYoutube(RequestHeaderUtil.getUserId(), title, video, uri.toString());
			LOGGER.info("Movie YouTube video added");
			return MovieServiceImple.toDto(movieDao.findById(added));
		}
		checkHost(uri);
		if (movieDao.countUploadingBy(RequestHeaderUtil.getUserId()) > 0 || movieDao.usedBytes() >= WealthServiceConstants.MOVIE_QUOTA_BYTES
				|| movieDir.toFile().getUsableSpace() < WealthServiceConstants.MOVIE_FREE_FLOOR_BYTES) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String id = movieDao.insertLink(RequestHeaderUtil.getUserId(), title, fileName(uri), uri.toString());
		try {
			Files.createDirectories(movieDir.resolve(id));
		} catch (IOException e) {
			movieDao.markFailed(id, "The movie folder could not be created");
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		worker.execute(() -> download(id, uri));
		LOGGER.info("Movie link download started");
		return MovieServiceImple.toDto(movieDao.findById(id));
	}

	// Runs on the worker; also called straight by tests.
	void download(String id, URI first) {
		Path folder = movieDir.resolve(id);
		try {
			URI uri = first;
			HttpResponse<InputStream> response = null;
			for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
				checkHost(uri);
				response = client.send(HttpRequest.newBuilder(uri).header("User-Agent", "Mozilla/5.0").timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
				int status = response.statusCode();
				if (status >= 300 && status < 400 && response.headers().firstValue("Location").isPresent()) {
					response.body().close();
					uri = uri.resolve(response.headers().firstValue("Location").get());
					if (hop == MAX_REDIRECTS) {
						throw new IOException("Too many redirects");
					}
					continue;
				}
				break;
			}
			if (response.statusCode() != 200) {
				response.body().close();
				fail(id, folder, "The link answered HTTP " + response.statusCode());
				return;
			}
			long declared = response.headers().firstValueAsLong("Content-Length").orElse(-1);
			if (declared > WealthServiceConstants.MOVIE_MAX_FILE_BYTES) {
				response.body().close();
				fail(id, folder, "The file is larger than " + WealthServiceConstants.MOVIE_MAX_FILE_BYTES / (1024 * 1024 * 1024) + " GB");
				return;
			}
			long written = copy(id, folder, response.body(), declared);
			if (written < 0) {
				return;
			}
			movieDao.setSize(id, written, written);
			MovieUploadServiceImple.finish(movieDao, movieDir, id, written);
		} catch (KarthiException e) {
			fail(id, folder, "The link address is not allowed");
		} catch (IOException e) {
			fail(id, folder, "The download stopped: " + e.getClass().getSimpleName());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			fail(id, folder, "The download was interrupted");
		}
	}

	// Streams the body to the disk; returns the bytes written, or -1 when it stopped (cancelled, too big, or disk low) and the movie was already closed.
	private long copy(String id, Path folder, InputStream body, long declared) throws IOException {
		long written = 0;
		long nextTick = TICK_BYTES;
		byte[] buffer = new byte[BUFFER];
		try (InputStream in = body; OutputStream out = Files.newOutputStream(folder.resolve("movie"))) {
			int read;
			while ((read = in.read(buffer)) >= 0) {
				out.write(buffer, 0, read);
				written += read;
				if (written > WealthServiceConstants.MOVIE_MAX_FILE_BYTES) {
					fail(id, folder, "The file is larger than " + WealthServiceConstants.MOVIE_MAX_FILE_BYTES / (1024 * 1024 * 1024) + " GB");
					return -1;
				}
				if (written >= nextTick) {
					nextTick += TICK_BYTES;
					WealthMovieEntity now = movieDao.findById(id);
					if (now == null || !WealthServiceConstants.MOVIE_STATUS_UPLOADING.equals(now.getStatus())) {
						MovieServiceImple.removeFolder(movieDir, folder);
						return -1;
					}
					if (movieDir.toFile().getUsableSpace() < WealthServiceConstants.MOVIE_FREE_FLOOR_BYTES) {
						fail(id, folder, "The movie disk is almost full");
						return -1;
					}
					movieDao.setSize(id, Math.max(declared, written), written);
				}
			}
		}
		return written;
	}

	private void fail(String id, Path folder, String reason) {
		movieDao.markFailed(id, reason);
		MovieServiceImple.removeFolder(movieDir, folder);
	}

	private static URI parse(String text) {
		try {
			URI uri = new URI(text);
			String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
			return ("http".equals(scheme) || "https".equals(scheme)) && uri.getHost() != null && uri.getUserInfo() == null ? uri : null;
		} catch (java.net.URISyntaxException e) {
			return null;
		}
	}

	// The 11-character video id of a YouTube watch, short, embed, shorts or live link; null for any other address.
	static String youtubeId(URI uri) {
		String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(java.util.Locale.ROOT);
		String path = uri.getPath() == null ? "" : uri.getPath();
		String id = null;
		if ("youtu.be".equals(host)) {
			id = path.length() > 1 ? path.substring(1) : null;
		} else if (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtube-nocookie.com") || host.endsWith(".youtube-nocookie.com")) {
			java.util.regex.Matcher inPath = java.util.regex.Pattern.compile("^/(?:embed|shorts|live|v)/([^/?]+)").matcher(path);
			if (inPath.find()) {
				id = inPath.group(1);
			} else if (uri.getRawQuery() != null) {
				for (String pair : uri.getRawQuery().split("&")) {
					if (pair.startsWith("v=")) {
						id = pair.substring(2);
					}
				}
			}
		}
		return id != null && id.matches("[A-Za-z0-9_-]{11}") ? id : null;
	}

	private static String fileName(URI uri) {
		String path = uri.getPath() == null ? "" : uri.getPath();
		String last = path.substring(path.lastIndexOf('/') + 1);
		return last.isBlank() ? "movie" : last.length() > 200 ? last.substring(0, 200) : last;
	}

	// Refuses an address that is not on the public internet: this machine, the private ranges, link-local (cloud metadata), shared address space or multicast.
	void checkHost(URI uri) {
		if (allowPrivateHosts) {
			return;
		}
		try {
			for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
				if (isInternal(address)) {
					throw new KarthiException(BaseError.INVALID_REQUEST);
				}
			}
		} catch (java.net.UnknownHostException e) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}

	static boolean isInternal(InetAddress a) {
		byte[] b = a.getAddress();
		boolean shared = b.length == 4 && (b[0] & 0xFF) == 100 && (b[1] & 0xC0) == 64;
		boolean ula = b.length == 16 && (b[0] & 0xFE) == 0xFC;
		boolean zero = b.length == 4 && b[0] == 0;
		return a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress() || a.isMulticastAddress() || shared || ula || zero;
	}
}

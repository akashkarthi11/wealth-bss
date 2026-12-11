package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfMovieUploadService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.movie.MovieDto;
import com.wealth.common.model.dto.movie.MovieUploadStartRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class MovieUploadServiceImple implements IfMovieUploadService {

	private static final KarthiLogger LOGGER = new KarthiLogger(MovieUploadServiceImple.class);
	private static final String ID_PATTERN = "[0-9a-fA-F-]{36}";
	private static final String FILE_NAME = "movie";
	private static final int BUFFER = 1024 * 1024;

	private final IfRequestContextService requestContextService;
	private final IfWealthMovieDao movieDao;
	private final Path movieDir;
	private final Map<String, TreeMap<Long, Long>> received = new ConcurrentHashMap<>();

	public MovieUploadServiceImple(IfRequestContextService requestContextService, IfWealthMovieDao movieDao, @Value("${wealth.movies.dir:/opt/wealth/movies}") String movieDir) {
		this.requestContextService = requestContextService;
		this.movieDao = movieDao;
		this.movieDir = Path.of(movieDir);
	}

	@Override
	public MovieDto start(MovieUploadStartRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_MOVIES);
		if (request == null || request.getTitle() == null || request.getFileName() == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String title = request.getTitle().trim();
		String lower = request.getFileName().trim().toLowerCase(Locale.ROOT);
		String type = lower.endsWith(".mp4") ? "video/mp4" : lower.endsWith(".webm") ? "video/webm" : null;
		long size = request.getSizeBytes();
		if (title.isEmpty() || title.length() > 200 || type == null || size <= 0 || size > WealthServiceConstants.MOVIE_MAX_FILE_BYTES) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (movieDao.countUploadingBy(RequestHeaderUtil.getUserId()) > 0 || movieDao.usedBytes() + size > WealthServiceConstants.MOVIE_QUOTA_BYTES
				|| movieDir.toFile().getUsableSpace() - size < WealthServiceConstants.MOVIE_FREE_FLOOR_BYTES) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String id = movieDao.insertUploading(RequestHeaderUtil.getUserId(), title, request.getFileName().trim(), type, size);
		try {
			Files.createDirectories(movieDir.resolve(id));
		} catch (IOException e) {
			movieDao.markFailed(id, "The movie folder could not be created");
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		LOGGER.info("Movie upload started");
		return MovieServiceImple.toDto(movieDao.findById(id));
	}

	@Override
	public MovieDto chunk(String id, long offset, long contentLength, InputStream body) {
		WealthMovieEntity movie = uploading(id);
		long max = Math.min(WealthServiceConstants.MOVIE_MAX_CHUNK_BYTES, movie.getSizeBytes() - offset);
		// Chunks may arrive in any order and several at once; resending a range is harmless.
		if (offset < 0 || offset >= movie.getSizeBytes() || contentLength <= 0 || contentLength > max) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		long written = 0;
		try (FileChannel channel = FileChannel.open(movieDir.resolve(id).resolve(FILE_NAME), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
			channel.position(offset);
			byte[] buffer = new byte[BUFFER];
			while (written < contentLength) {
				int read = body.read(buffer, 0, (int) Math.min(buffer.length, contentLength - written));
				if (read < 0) {
					break;
				}
				channel.write(ByteBuffer.wrap(buffer, 0, read));
				written += read;
			}
		} catch (IOException e) {
			LOGGER.error("Movie chunk write stopped: " + e.getMessage());
		} finally {
			record(id, movie.getUploadedBytes(), offset, offset + written);
		}
		if (written != contentLength) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return MovieServiceImple.toDto(movieDao.findById(id));
	}

	// Remembers which byte ranges have arrived; the saved count is the unbroken stretch from the start.
	private void record(String id, long uploaded, long from, long to) {
		TreeMap<Long, Long> ranges = received.computeIfAbsent(id, k -> new TreeMap<>());
		synchronized (ranges) {
			if (uploaded > 0) {
				merge(ranges, 0, uploaded);
			}
			long before = ranges.getOrDefault(0L, 0L);
			if (to > from) {
				merge(ranges, from, to);
			}
			long after = ranges.getOrDefault(0L, 0L);
			if (after > before || (after > 0 && after > uploaded)) {
				movieDao.setUploaded(id, after);
			}
		}
	}

	static void merge(TreeMap<Long, Long> ranges, long from, long to) {
		long start = from;
		long end = to;
		Map.Entry<Long, Long> before = ranges.floorEntry(start);
		if (before != null && before.getValue() >= start) {
			start = before.getKey();
			end = Math.max(end, before.getValue());
		}
		Map.Entry<Long, Long> next = ranges.ceilingEntry(start);
		while (next != null && next.getKey() <= end) {
			end = Math.max(end, next.getValue());
			ranges.remove(next.getKey());
			next = ranges.ceilingEntry(start);
		}
		ranges.put(start, end);
	}

	@Override
	public MovieDto complete(String id) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_MOVIES);
		WealthMovieEntity movie = uploading(id);
		if (!MovieServiceImple.mayManage(isAdmin(), movie, RequestHeaderUtil.getUserId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		received.remove(id);
		if (movie.getUploadedBytes() != movie.getSizeBytes()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		finish(movieDao, movieDir, id, movie.getSizeBytes());
		return MovieServiceImple.toDto(movieDao.findById(id));
	}

	// Looks at the saved file: ready with what it showed, or failed with a reason and the folder removed. Shared by the chunked upload and the link download.
	static void finish(IfWealthMovieDao movieDao, Path movieDir, String id, long expectedSize) {
		Path file = movieDir.resolve(id).resolve(FILE_NAME);
		String problem = null;
		MovieFileInspector.Info info = null;
		try {
			if (Files.size(file) != expectedSize) {
				problem = "The saved file size does not match";
			} else {
				info = MovieFileInspector.inspect(file);
				if (info == null) {
					problem = "The file is not an MP4 or WebM video";
				} else if (isHevc(info.codec())) {
					problem = "H.265 (HEVC) does not play in most browsers; use an H.264 file";
				}
			}
		} catch (IOException e) {
			problem = "The file could not be read";
		}
		if (problem != null) {
			movieDao.markFailed(id, problem);
			MovieServiceImple.removeFolder(movieDir, movieDir.resolve(id));
		} else {
			if ("webm".equals(info.container())) {
				movieDao.setContentType(id, "video/webm");
			}
			movieDao.markReady(id, info.width(), info.height(), info.codec());
		}
	}

	private static boolean isHevc(String codec) {
		String name = codec == null ? "" : codec.toLowerCase(Locale.ROOT);
		return name.startsWith("hev") || name.startsWith("hvc");
	}

	private boolean isAdmin() {
		try {
			requestContextService.requireAdmin();
			return true;
		} catch (KarthiException e) {
			return false;
		}
	}

	private WealthMovieEntity uploading(String id) {
		if (id == null || !id.matches(ID_PATTERN)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		WealthMovieEntity movie = movieDao.findById(id);
		if (movie == null || !WealthServiceConstants.MOVIE_STATUS_UPLOADING.equals(movie.getStatus()) || !"file".equals(movie.getSourceType())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return movie;
	}
}

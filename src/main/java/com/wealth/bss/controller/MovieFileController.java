package com.wealth.bss.controller;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.config.MovieTicketSigner;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfMovieUploadService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.movie.MovieDto;

import jakarta.servlet.http.HttpServletRequest;

// The only paths the movie address (tunnel) serves. No login: every call carries a signed ticket (query t) for this movie and scope; the bytes are streamed, never held in memory.
@RestController
@RequestMapping(WealthServiceConstants.MOVIE_FILE_BASE)
public class MovieFileController {

	private final MovieTicketSigner signer;
	private final IfMovieUploadService uploadService;
	private final IfWealthMovieDao movieDao;
	private final ApiResponseTemplate responseTemplate;
	private final java.nio.file.Path movieDir;

	public MovieFileController(MovieTicketSigner signer, IfMovieUploadService uploadService, IfWealthMovieDao movieDao, ApiResponseTemplate responseTemplate,
			@Value("${wealth.movies.dir:/opt/wealth/movies}") String movieDir) {
		this.signer = signer;
		this.uploadService = uploadService;
		this.movieDao = movieDao;
		this.responseTemplate = responseTemplate;
		this.movieDir = java.nio.file.Path.of(movieDir);
	}

	@PutMapping(WealthServiceConstants.MOVIE_FILE_CHUNK)
	public ResponseEntity<ApiResponse<MovieDto, Void>> chunk(@PathVariable("id") String id, @RequestParam("offset") long offset, @RequestParam("t") String ticket,
			HttpServletRequest request) throws KarthiException, IOException {
		allow(ticket, WealthServiceConstants.MOVIE_SCOPE_UPLOAD, id);
		return responseTemplate.apires(uploadService.chunk(id, offset, request.getContentLengthLong(), request.getInputStream()), BaseError.Success);
	}

	@GetMapping(WealthServiceConstants.MOVIE_FILE_STREAM)
	public ResponseEntity<StreamingResponseBody> stream(@PathVariable("id") String id, @RequestParam("t") String ticket, @RequestParam(value = "download", required = false) String download,
			@RequestHeader(value = HttpHeaders.RANGE, required = false) String range) throws IOException {
		boolean saving = download != null;
		allow(ticket, saving ? WealthServiceConstants.MOVIE_SCOPE_DOWNLOAD : WealthServiceConstants.MOVIE_SCOPE_WATCH, id);
		WealthMovieEntity movie = movieDao.findById(id);
		FileSystemResource file = new FileSystemResource(movieDir.resolve(id).resolve("movie"));
		if (movie == null || !WealthServiceConstants.MOVIE_STATUS_READY.equals(movie.getStatus()) || !file.isFile()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if ("mp3".equals(download)) {
			return mp3(movie, file.getFile().toPath());
		}
		long length = file.contentLength();
		MediaType type = MediaType.parseMediaType(movie.getContentType() == null ? "video/mp4" : movie.getContentType());
		long[] bounds = bounds(range, length, !saving);
		if (bounds == null) {
			return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE).header(HttpHeaders.CONTENT_RANGE, "bytes */" + length).build();
		}
		Path path = file.getFile().toPath();
		long count = bounds[1] - bounds[0] + 1;
		StreamingResponseBody body = sink -> copy(path, bounds[0], count, sink);
		String name = downloadName(movie);
		String disposition = saving ? "attachment; filename=\"" + name + "\"" : "inline";
		if (range == null) {
			return ResponseEntity.ok().contentType(type).contentLength(length).header(HttpHeaders.ACCEPT_RANGES, "bytes").header(HttpHeaders.CONTENT_DISPOSITION, disposition).body(body);
		}
		return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT).contentType(type).contentLength(count).header(HttpHeaders.ACCEPT_RANGES, "bytes").header(HttpHeaders.CONTENT_DISPOSITION, disposition)
				.header(HttpHeaders.CONTENT_RANGE, "bytes " + bounds[0] + "-" + bounds[1] + "/" + length).body(body);
	}

	// The name the browser saves under: the title with the right extension. A video added by link has the link's own file name (download.php), which is not a name to save under.
	static String downloadName(WealthMovieEntity movie) {
		String title = movie.getTitle() == null ? "" : movie.getTitle().replaceAll("[^A-Za-z0-9._ -]", "_").trim();
		String own = movie.getFileName() == null ? "" : movie.getFileName().replaceAll("[^A-Za-z0-9._ -]", "_").trim();
		String type = movie.getContentType() == null ? "" : movie.getContentType().toLowerCase(java.util.Locale.ROOT);
		String extension = type.contains("webm") ? ".webm" : ".mp4";
		String base = title.isEmpty() ? own : title;
		if (base.isEmpty()) {
			base = "movie";
		}
		return base.toLowerCase(java.util.Locale.ROOT).endsWith(extension) ? base : base + extension;
	}

	// The sound track as an MP3, made by ffmpeg while it streams (one at a time; the server is small). 503 while another one runs.
	private static final java.util.concurrent.Semaphore MP3_SLOT = new java.util.concurrent.Semaphore(1);

	private ResponseEntity<StreamingResponseBody> mp3(WealthMovieEntity movie, Path path) {
		if (!MP3_SLOT.tryAcquire()) {
			return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "60").build();
		}
		String base = (movie.getTitle() == null || movie.getTitle().isBlank() ? "movie" : movie.getTitle()).replaceAll("[^A-Za-z0-9._ -]", "_");
		StreamingResponseBody body = sink -> {
			Process process = null;
			try {
				process = new ProcessBuilder("nice", "-n", "19", "ffmpeg", "-nostdin", "-loglevel", "error", "-i", path.toString(), "-vn", "-c:a", "libmp3lame", "-b:a", "192k", "-f", "mp3", "pipe:1")
						.redirectError(ProcessBuilder.Redirect.DISCARD).start();
				process.getInputStream().transferTo(sink);
			} finally {
				if (process != null) {
					process.destroy();
				}
				MP3_SLOT.release();
			}
		};
		return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/mpeg")).header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + base + ".mp3\"").body(body);
	}

	// Copies count bytes from position, 64 KB at a time, so nothing large is held in memory.
	static void copy(Path path, long position, long count, java.io.OutputStream sink) throws IOException {
		try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
			ByteBuffer buffer = ByteBuffer.allocate(65536);
			long left = count;
			long at = position;
			while (left > 0) {
				buffer.clear();
				buffer.limit((int) Math.min(buffer.capacity(), left));
				int read = channel.read(buffer, at);
				if (read < 0) {
					break;
				}
				sink.write(buffer.array(), 0, read);
				at += read;
				left -= read;
			}
		}
	}

	private void allow(String ticket, String scope, String id) {
		MovieTicketSigner.Ticket checked = signer.verify(ticket);
		if (checked == null || !scope.equals(checked.scope()) || !checked.movieId().equals(id)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}

	// {first, last} byte of the slice to send (never more than the slice size), or null when the range cannot be met. No header means the whole file.
	static long[] bounds(String range, long length) {
		return bounds(range, length, true);
	}

	// sliced false (a download): the whole range asked for, so a browser that resumes a saved file gets the rest, not one slice.
	static long[] bounds(String range, long length, boolean sliced) {
		if (range == null) {
			return new long[] { 0, length - 1 };
		}
		if (!range.startsWith("bytes=") || range.contains(",") || length <= 0) {
			return null;
		}
		try {
			String[] parts = range.substring(6).trim().split("-", -1);
			long first;
			long last;
			if (parts[0].isEmpty()) {
				long tail = Long.parseLong(parts[1]);
				first = Math.max(0, length - tail);
				last = length - 1;
			} else {
				first = Long.parseLong(parts[0]);
				last = parts[1].isEmpty() ? length - 1 : Math.min(Long.parseLong(parts[1]), length - 1);
			}
			if (first < 0 || first > last || first >= length) {
				return null;
			}
			return new long[] { first, sliced ? Math.min(last, first + WealthServiceConstants.MOVIE_STREAM_SLICE_BYTES - 1) : last };
		} catch (RuntimeException e) {
			return null;
		}
	}
}

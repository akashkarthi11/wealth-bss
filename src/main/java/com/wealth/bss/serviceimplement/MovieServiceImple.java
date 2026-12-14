package com.wealth.bss.serviceimplement;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthMovieDao;
import com.wealth.bss.common.model.entity.WealthMovieEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfMovieService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.movie.MovieActionRequestDto;
import com.wealth.common.model.dto.movie.MovieDto;
import com.wealth.common.model.dto.movie.MovieListDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class MovieServiceImple implements IfMovieService {

	private static final KarthiLogger LOGGER = new KarthiLogger(MovieServiceImple.class);
	private static final DateTimeFormatter IST = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX").withZone(ZoneId.of(WealthServiceConstants.BROKER_ZONE));

	private final IfRequestContextService requestContextService;
	private final IfWealthMovieDao movieDao;
	private final Path movieDir;

	public MovieServiceImple(IfRequestContextService requestContextService, IfWealthMovieDao movieDao, @Value("${wealth.movies.dir:/opt/wealth/movies}") String movieDir) {
		this.requestContextService = requestContextService;
		this.movieDao = movieDao;
		this.movieDir = Path.of(movieDir);
	}

	@Override
	public MovieListDto list() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_MOVIES);
		return build();
	}

	// An admin may manage every video; anyone else only their own.
	static boolean mayManage(boolean admin, WealthMovieEntity movie, String userId) {
		return admin || userId != null && userId.equals(movie.getOwnerId());
	}

	private boolean admin() {
		try {
			requestContextService.requireAdmin();
			return true;
		} catch (KarthiException e) {
			return false;
		}
	}

	@Override
	public MovieListDto act(MovieActionRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_MOVIES);
		if (request == null || request.getId() == null || request.getAction() == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String id = request.getId().trim();
		if (!id.matches("[0-9a-fA-F-]{36}")) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		WealthMovieEntity movie = movieDao.findById(id);
		if (movie == null || !mayManage(admin(), movie, RequestHeaderUtil.getUserId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		boolean done = switch (request.getAction()) {
		case WealthServiceConstants.MOVIE_ACTION_ARCHIVE -> movieDao.archive(id);
		case WealthServiceConstants.MOVIE_ACTION_RESTORE -> movieDao.restore(id);
		case WealthServiceConstants.MOVIE_ACTION_DELETE -> delete(movie);
		default -> throw new KarthiException(BaseError.INVALID_REQUEST);
		};
		if (!done) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		LOGGER.info("Movie " + request.getAction() + " done");
		return build();
	}

	// The row is marked first; the folder goes next, so a failed file removal never leaves a ready row without a file.
	private boolean delete(WealthMovieEntity movie) {
		if (!movieDao.markDeleted(movie.getId())) {
			return false;
		}
		removeFolder(movieDir, movieDir.resolve(movie.getId()));
		return true;
	}

	static void removeFolder(Path movieDir, Path folder) {
		if (!Files.isDirectory(folder) || !folder.normalize().startsWith(movieDir.normalize())) {
			return;
		}
		try (Stream<Path> walk = Files.walk(folder)) {
			for (Path path : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) {
				Files.delete(path);
			}
		} catch (IOException e) {
			LOGGER.error("Movie folder not fully removed: " + e.getMessage());
		}
	}

	private MovieListDto build() {
		List<MovieDto> rows = new ArrayList<>();
		boolean admin = admin();
		String me = RequestHeaderUtil.getUserId();
		for (WealthMovieEntity movie : movieDao.findAll()) {
			boolean mine = mayManage(admin, movie, me);
			if (mine || WealthServiceConstants.MOVIE_STATUS_READY.equals(movie.getStatus())) {
				MovieDto dto = toDto(movie);
				dto.setCanManage(mine);
				rows.add(dto);
			}
		}
		File disk = movieDir.toFile();
		MovieListDto list = new MovieListDto();
		list.setRows(rows);
		list.setUsedBytes(movieDao.usedBytes());
		list.setQuotaBytes(WealthServiceConstants.MOVIE_QUOTA_BYTES);
		list.setFreeBytes(disk.exists() ? disk.getUsableSpace() : 0);
		list.setMaxFileBytes(WealthServiceConstants.MOVIE_MAX_FILE_BYTES);
		return list;
	}

	static MovieDto toDto(WealthMovieEntity movie) {
		MovieDto dto = new MovieDto();
		dto.setId(movie.getId());
		dto.setTitle(movie.getTitle());
		dto.setFileName(movie.getFileName());
		dto.setContentType(movie.getContentType());
		dto.setSizeBytes(movie.getSizeBytes());
		dto.setUploadedBytes(movie.getUploadedBytes());
		dto.setWidth(movie.getWidth());
		dto.setHeight(movie.getHeight());
		dto.setVideoCodec(movie.getVideoCodec());
		dto.setSourceType(movie.getSourceType());
		dto.setStatus(movie.getStatus());
		dto.setErrorText(movie.getErrorText());
		dto.setArchivedAt(time(movie.getArchivedAt()));
		dto.setCreatedAt(time(movie.getCreatedAt()));
		dto.setOwnerName(movie.getOwnerName());
		dto.setYoutubeId(WealthServiceConstants.MOVIE_TYPE_YOUTUBE.equals(movie.getContentType()) ? movie.getFileName() : "");
		return dto;
	}

	private static String time(Timestamp stamp) {
		return stamp == null ? "" : IST.format(stamp.toInstant());
	}
}

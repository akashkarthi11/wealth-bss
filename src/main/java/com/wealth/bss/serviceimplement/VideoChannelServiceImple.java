package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoChannelService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class VideoChannelServiceImple implements IfVideoChannelService {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoChannelServiceImple.class);
	static final String NOTE_NAME_TAKEN = "You already have a channel with this name.";
	static final String NOTE_SIGNIN_OK = "Google accepts the sign-in.";
	static final String NOTE_SIGNIN_ENDED = "Google no longer accepts the sign-in.";
	static final String NOTE_SIGNIN_UNSURE = "Google could not be asked just now. Try again in a while.";
	static final String NOTE_SIGNIN_NONE = "The app keeps no YouTube sign-in for this channel.";
	static final String NOTE_SIGNIN_FORGOTTEN = "The app has forgotten the sign-in.";
	static final String SIGNIN_OK = "ok";
	static final String SIGNIN_ENDED = "ended";
	// The tick looks once an hour; a sign-in Google accepted is asked about again after this long.
	static final Duration SIGNIN_LOOK_EVERY = Duration.ofHours(1);
	static final Duration SIGNIN_CHECK_EVERY = Duration.ofHours(20);
	private static final String SCOPE_ROOT = "https://www.googleapis.com/auth/";
	private static final ObjectMapper JSON = new ObjectMapper();
	static final String NOTE_TOO_MANY = "You can have at most 10 channels.";
	static final int CHANNELS_MAX = 10;
	private static final int ID_LENGTH = 36;
	private static final int TITLE_MAX = 80;
	private static final int TOPIC_MAX = 200;
	private static final int LINE_MAX = 200;
	private static final int WORDS_MAX = 24;
	// The languages a video can be made in today; the first of a channel's list is the language of the sound.
	private static final Set<String> LANGUAGES = Set.of("ta", "en");
	private static final Pattern WORD = Pattern.compile("^[a-z0-9 ]{2,60}$");
	private static final Pattern TIME = Pattern.compile("^([01][0-9]|2[0-3]):[0-5][0-9]$");

	private final IfWealthVideoChannelDao dao;
	private final IfRequestContextService requestContextService;
	private final SettingsCipher cipher;
	private final YoutubeClient youtube;
	private final Clock clock;
	private final Executor worker;
	private volatile Instant nextSigninLook = Instant.EPOCH;

	@Autowired
	public VideoChannelServiceImple(IfWealthVideoChannelDao dao, IfRequestContextService requestContextService, SettingsCipher cipher, YoutubeClient youtube) {
		this(dao, requestContextService, cipher, youtube, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "video-channels");
			thread.setDaemon(true);
			return thread;
		}));
	}

	VideoChannelServiceImple(IfWealthVideoChannelDao dao, IfRequestContextService requestContextService, SettingsCipher cipher, YoutubeClient youtube, Clock clock, Executor worker) {
		this.dao = dao;
		this.requestContextService = requestContextService;
		this.cipher = cipher;
		this.youtube = youtube;
		this.clock = clock;
		this.worker = worker;
	}

	@Override
	public VideoChannelsDto list() {
		requestContextService.requireAdmin();
		return read(RequestHeaderUtil.getUserId(), null, null);
	}

	@Override
	public VideoChannelsDto save(VideoChannelDto request) {
		requestContextService.requireAdmin();
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		VideoChannelDto clean = clean(request);
		List<VideoChannelDto> mine = dao.findByUser(userId);
		boolean fresh = clean.getId() == null;
		if (!fresh && mine.stream().noneMatch(one -> one.getId().equals(clean.getId()))) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (mine.stream().anyMatch(one -> !one.getId().equals(clean.getId()) && one.getTitle().equalsIgnoreCase(clean.getTitle()))) {
			return read(userId, null, NOTE_NAME_TAKEN);
		}
		if (fresh && mine.size() >= CHANNELS_MAX) {
			return read(userId, null, NOTE_TOO_MANY);
		}
		if (fresh) {
			return read(userId, dao.insert(userId, clean), null);
		}
		// false = the channel went away a moment ago; the list shows what there is now.
		return read(userId, dao.update(userId, clean) ? clean.getId() : null, null);
	}

	@Override
	public VideoChannelsDto checkYoutube(VideoChannelDto request) {
		requestContextService.requireAdmin();
		String userId = RequestHeaderUtil.getUserId();
		String id = ownChannel(userId, request);
		String stored = dao.findSignin(userId, id);
		if (stored == null) {
			return read(userId, null, NOTE_SIGNIN_NONE);
		}
		String found = verify(id, stored);
		return read(userId, null, found == null ? NOTE_SIGNIN_UNSURE : SIGNIN_OK.equals(found) ? NOTE_SIGNIN_OK : NOTE_SIGNIN_ENDED);
	}

	@Override
	public VideoChannelsDto forgetYoutube(VideoChannelDto request) {
		requestContextService.requireAdmin();
		String userId = RequestHeaderUtil.getUserId();
		return read(userId, null, dao.clearSignin(userId, ownChannel(userId, request)) ? NOTE_SIGNIN_FORGOTTEN : NOTE_SIGNIN_NONE);
	}

	@Override
	public void checkSigninsDue() {
		Instant now = Instant.now(clock);
		if (now.isBefore(nextSigninLook)) {
			return;
		}
		// Set before the work starts, so the next tick does not start a second look.
		nextSigninLook = now.plus(SIGNIN_LOOK_EVERY);
		worker.execute(() -> {
			try {
				for (IfWealthVideoChannelDao.Signin one : dao.findSigninsDue(now.minus(SIGNIN_CHECK_EVERY))) {
					verify(one.channelId(), one.stored());
				}
			} catch (RuntimeException e) {
				LOGGER.warn("The YouTube sign-ins could not be checked (" + e.getClass().getSimpleName() + ")");
			}
		});
	}

	// The id asked for, when it is one of the user's own channels; anything else is refused.
	private String ownChannel(String userId, VideoChannelDto request) {
		String id = request == null || request.getId() == null ? "" : request.getId().trim();
		if (id.length() != ID_LENGTH || dao.findByUser(userId).stream().noneMatch(one -> one.getId().equals(id))) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return id;
	}

	// Asks Google and saves what it says: ok or ended. null = Google could not be asked, and the saved state stays as it is.
	private String verify(String id, String stored) {
		if (!cipher.isConfigured()) {
			return null;
		}
		JsonNode signin = signin(cipher.decrypt(stored));
		if (signin == null) {
			LOGGER.warn("A channel's YouTube sign-in cannot be read on this server");
			dao.saveSigninCheck(id, SIGNIN_ENDED, null);
			return SIGNIN_ENDED;
		}
		try {
			YoutubeClient.Access access = youtube.access(signin.path("clientId").asText(""), signin.path("clientSecret").asText(""), signin.path("refreshToken").asText(""));
			dao.saveSigninCheck(id, SIGNIN_OK, rights(access.scope()));
			return SIGNIN_OK;
		} catch (ExternalApiException e) {
			if (e.code() != Code.AUTH_REFUSED) {
				LOGGER.warn("A channel's YouTube sign-in could not be checked (" + e.code() + ")");
				return null;
			}
			dao.saveSigninCheck(id, SIGNIN_ENDED, null);
			return SIGNIN_ENDED;
		}
	}

	// The kept sign-in: clientId, clientSecret and refreshToken as JSON; null when it is not that.
	private static JsonNode signin(String plain) {
		try {
			JsonNode node = plain == null ? null : JSON.readTree(plain);
			return node != null && !node.path("clientId").asText("").isBlank() && !node.path("clientSecret").asText("").isBlank() && !node.path("refreshToken").asText("").isBlank() ? node : null;
		} catch (JsonProcessingException e) {
			return null;
		}
	}

	// Google's scope addresses as the app's words (upload, manage, numbers); null when Google named none, so the saved words stay.
	static String rights(String scope) {
		if (scope == null || scope.isBlank()) {
			return null;
		}
		Set<String> granted = new HashSet<>(Arrays.asList(scope.trim().split("\\s+")));
		boolean all = granted.contains(SCOPE_ROOT + "youtube");
		List<String> rights = new ArrayList<>();
		if (all || granted.contains(SCOPE_ROOT + "youtube.upload")) {
			rights.add("upload");
		}
		if (all || granted.contains(SCOPE_ROOT + "youtube.force-ssl")) {
			rights.add("manage");
		}
		if (granted.contains(SCOPE_ROOT + "yt-analytics.readonly")) {
			rights.add("numbers");
		}
		return String.join(" ", rights);
	}

	private VideoChannelsDto read(String userId, String savedId, String note) {
		VideoChannelsDto view = new VideoChannelsDto();
		view.setChannels(dao.findCards(userId, LocalDate.now(clock)));
		view.setSavedId(savedId);
		view.setNote(note);
		return view;
	}

	// The request as it is stored; anything that is not a valid setting is refused.
	private static VideoChannelDto clean(VideoChannelDto request) {
		VideoChannelDto clean = new VideoChannelDto();
		String id = request.getId() == null || request.getId().isBlank() ? null : request.getId().trim();
		String title = line(request.getTitle());
		String topic = line(request.getTopic());
		String descriptionLine = line(request.getDescriptionLine());
		List<String> languages = new ArrayList<>(new LinkedHashSet<>(request.getLanguages()));
		if (id != null && id.length() != ID_LENGTH || title.isEmpty() || title.length() > TITLE_MAX || topic.length() > TOPIC_MAX || descriptionLine.length() > LINE_MAX
				|| languages.isEmpty() || !LANGUAGES.containsAll(languages) || !time(request.getLongTime()) || !time(request.getShortTime())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		clean.setId(id);
		clean.setTitle(title);
		clean.setTopic(topic);
		clean.setDescriptionLine(descriptionLine);
		clean.setLanguages(languages);
		clean.setSearchWords(words(request.getSearchWords()));
		clean.setLongDays(days(request.getLongDays()));
		clean.setShortDays(days(request.getShortDays()));
		clean.setLongTime(request.getLongTime());
		clean.setShortTime(request.getShortTime());
		clean.setActive(request.isActive());
		return clean;
	}

	// Lower case, single spaces, each word once; a word that is not letters, digits and spaces is refused.
	private static List<String> words(List<String> asked) {
		Set<String> words = new LinkedHashSet<>();
		for (String one : asked) {
			String word = line(one).toLowerCase(Locale.ROOT);
			if (!WORD.matcher(word).matches()) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			words.add(word);
		}
		if (words.size() > WORDS_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return new ArrayList<>(words);
	}

	// At least one weekday, each 1 to 7, in order.
	private static List<Integer> days(List<Integer> asked) {
		if (asked.isEmpty() || asked.stream().anyMatch(day -> day == null || day < 1 || day > 7)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return new ArrayList<>(new TreeSet<>(asked));
	}

	private static boolean time(String value) {
		return value != null && TIME.matcher(value).matches();
	}

	private static String line(String value) {
		return value == null ? "" : value.replaceAll("<[^>]*>", " ").replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim();
	}
}

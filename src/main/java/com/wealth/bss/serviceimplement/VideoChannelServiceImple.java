package com.wealth.bss.serviceimplement;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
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
import com.wealth.bss.common.model.dao.IfWealthCommonConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.entity.WealthCommonConnectionEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.ExternalApiException.Code;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfChannelBlogSeoService;
import com.wealth.bss.serviceinterface.IfChannelBlogService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoChannelService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.VideoChannelConnectDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class VideoChannelServiceImple implements IfVideoChannelService {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoChannelServiceImple.class);
	static final String NOTE_NAME_TAKEN = "You already have a channel with this name.";
	static final String NOTE_COUNTRY_WORDS = "Add search words first: without them the ideas come from the list of Indian money words.";
	static final String NOTE_SIGNIN_OK = "Google accepts the sign-in.";
	static final String NOTE_SIGNIN_ENDED = "Google no longer accepts the sign-in.";
	static final String NOTE_SIGNIN_UNSURE = "Google could not be asked just now. Try again in a while.";
	static final String NOTE_SIGNIN_NONE = "The app keeps no YouTube sign-in for this channel.";
	static final String NOTE_SIGNIN_FORGOTTEN = "The app has forgotten the sign-in.";
	static final String NOTE_REMOVE_WHAT = "Removing %s deletes for good: %s, %s, %s, its numbers and the YouTube sign-in kept here.";
	static final String NOTE_REMOVE_OWN_KEY = " 1 AI key made only for this channel is deleted too (tools that use it stop working).";
	static final String NOTE_REMOVE_OWN_KEYS = " %d AI keys made only for this channel are deleted too (tools that use them stop working).";
	static final String NOTE_REMOVE_SHARED_KEY = " 1 key shared with other channels stays and loses this channel.";
	static final String NOTE_REMOVE_SHARED_KEYS = " %d keys shared with other channels stay and lose this channel.";
	static final String NOTE_REMOVE_YOUTUBE = " The channel and its videos on YouTube are not touched.";
	static final String NOTE_REMOVE_OLDEST = " This is the oldest channel of this Wealth: what is sent without a channel name (blog posts through an AI key, "
			+ "the laptop's numbers) then goes to the next oldest channel.";
	static final String NOTE_REMOVED = "Removed: %s.";
	static final String NOTE_REMOVE_GONE = "This channel was already removed.";
	static final String NOTE_CONNECT_NOT_SET_UP = "Connect with Google is not set up: the app has no Google client saved.";
	static final String NOTE_CONNECT_NO_KEY = "This server cannot keep a sign-in just now.";
	static final String NOTE_CONNECT_ENDED = "This connect link has ended or was already used. Start again from Channels.";
	static final String NOTE_CONNECT_GOOGLE = "Google did not complete the sign-in. Start again from Channels.";
	static final String NOTE_CONNECT_UNSURE = "Google could not be asked just now. Start again from Channels in a while.";
	static final String NOTE_CONNECT_NO_KEEP = "Google gave no sign-in the app can keep. Start again from Channels.";
	static final String NOTE_CONNECT_NO_UPLOAD = "The permission to upload videos was not given. Start again and allow every box on Google's page.";
	static final String NOTE_CONNECT_API_OFF = "The YouTube Data API is not switched on in the app's Google project, so YouTube cannot be asked. Nothing was kept.";
	static final String NOTE_CONNECT_YOUTUBE = "YouTube did not say which channel this sign-in is for. Nothing was kept. Start again from Channels.";
	static final String NOTE_CONNECT_NO_CHANNEL = "This Google account has no YouTube channel. Nothing was kept.";
	static final String NOTE_CONNECT_OTHER_CHANNEL = "This sign-in is for another YouTube channel (%s). Nothing was kept. Start again and choose the account of this channel.";
	static final String NOTE_CONNECT_TAKEN = "This YouTube channel is already connected to another channel in the app. Nothing was kept.";
	static final String NOTE_CONNECTED = "YouTube is connected: %s.";
	// The state of a connect: a clear mark so the return page knows it is YouTube's, then the encrypted user, channel, end time and one-time word.
	static final String STATE_PREFIX = "yt.";
	private static final String STATE_MARK = "yt";
	private static final String STATE_SEPARATOR = "|";
	private static final int STATE_PARTS = 5;
	static final Duration CONNECT_LIFE = Duration.ofMinutes(10);
	private static final String CONNECT_ONCE = "ytconnect:";
	private static final int NONCE_BYTES = 16;
	private static final Pattern YOUTUBE_CHANNEL = Pattern.compile("^UC[A-Za-z0-9_-]{22}$");
	private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");
	private static final String RIGHT_UPLOAD = "upload";
	static final String RIGHT_NUMBERS = "numbers";
	// A kept sign-in may hold a second part that only reads the numbers (the laptop's own numbers sign-in, moved into the app).
	static final String NUMBERS_TOKEN = "numbersRefreshToken";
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
	private static final String COUNTRY_INDIA = "IN";
	private static final Set<String> LANGUAGES = Set.of("ta", "en");
	// The countries a channel can be made for; the first of a channel's list is the main one.
	private static final Set<String> COUNTRIES = Set.of(COUNTRY_INDIA, "US", "GB", "CA", "AU");
	private static final Pattern WORD = Pattern.compile("^[a-z0-9 ]{2,60}$");
	private static final Pattern TIME = Pattern.compile("^([01][0-9]|2[0-3]):[0-5][0-9]$");

	private final IfWealthVideoChannelDao dao;
	private final IfRequestContextService requestContextService;
	private final SettingsCipher cipher;
	private final YoutubeClient youtube;
	private final IfWealthCommonConnectionDao commonDao;
	private final LoginRateLimiter rateLimiter;
	// The blogs' daily look runs with the sign-in look; null in a test without it.
	private final IfChannelBlogService blog;
	// The blogs' own SEO runs with the same look; null in a test without it.
	@Autowired(required = false)
	IfChannelBlogSeoService blogSeo;
	private final SecureRandom random = new SecureRandom();
	private final Clock clock;
	private final Executor worker;
	private volatile Instant nextSigninLook = Instant.EPOCH;

	@Autowired
	public VideoChannelServiceImple(IfWealthVideoChannelDao dao, IfRequestContextService requestContextService, SettingsCipher cipher, YoutubeClient youtube, IfWealthCommonConnectionDao commonDao,
			LoginRateLimiter rateLimiter, IfChannelBlogService blog) {
		this(dao, requestContextService, cipher, youtube, commonDao, rateLimiter, blog, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)), Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "video-channels");
			thread.setDaemon(true);
			return thread;
		}));
	}

	// Without the saved Google client and the one-time counter: Connect with Google then says it is not set up.
	VideoChannelServiceImple(IfWealthVideoChannelDao dao, IfRequestContextService requestContextService, SettingsCipher cipher, YoutubeClient youtube, Clock clock, Executor worker) {
		this(dao, requestContextService, cipher, youtube, null, null, clock, worker);
	}

	VideoChannelServiceImple(IfWealthVideoChannelDao dao, IfRequestContextService requestContextService, SettingsCipher cipher, YoutubeClient youtube, IfWealthCommonConnectionDao commonDao,
			LoginRateLimiter rateLimiter, Clock clock, Executor worker) {
		this(dao, requestContextService, cipher, youtube, commonDao, rateLimiter, null, clock, worker);
	}

	VideoChannelServiceImple(IfWealthVideoChannelDao dao, IfRequestContextService requestContextService, SettingsCipher cipher, YoutubeClient youtube, IfWealthCommonConnectionDao commonDao,
			LoginRateLimiter rateLimiter, IfChannelBlogService blog, Clock clock, Executor worker) {
		this.dao = dao;
		this.requestContextService = requestContextService;
		this.cipher = cipher;
		this.youtube = youtube;
		this.commonDao = commonDao;
		this.rateLimiter = rateLimiter;
		this.blog = blog;
		this.clock = clock;
		this.worker = worker;
	}

	@Override
	public VideoChannelsDto list() {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		return read(RequestHeaderUtil.getUserId(), null, null);
	}

	@Override
	public VideoChannelsDto save(VideoChannelDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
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
		if (!clean.getCountries().isEmpty() && !clean.getCountries().contains(COUNTRY_INDIA) && clean.getSearchWords().isEmpty()) {
			return read(userId, null, NOTE_COUNTRY_WORDS);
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
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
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
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		return read(userId, null, dao.clearSignin(userId, ownChannel(userId, request)) ? NOTE_SIGNIN_FORGOTTEN : NOTE_SIGNIN_NONE);
	}

	@Override
	public VideoChannelsDto remove(VideoChannelDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		VideoChannelDto mine = ownChannelRow(userId, request);
		// The channel's own name typed back is the confirmation; without it nothing is removed.
		if (request.getTitle() == null || !mine.getTitle().equals(request.getTitle().trim())) {
			long[] load = dao.removalLoad(userId, mine.getId());
			if (load == null) {
				return read(userId, null, NOTE_REMOVE_GONE);
			}
			return read(userId, null, removalNote(mine.getTitle(), load));
		}
		boolean removed = dao.remove(userId, mine.getId());
		LOGGER.info("Video channel remove | done=" + removed);
		return removed ? read(userId, mine.getId(), String.format(NOTE_REMOVED, mine.getTitle())) : read(userId, null, NOTE_REMOVE_GONE);
	}

	@Override
	public VideoChannelConnectDto connectYoutubeUrl(VideoChannelConnectDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		VideoChannelDto asked = new VideoChannelDto();
		asked.setId(request == null ? null : request.getId());
		String id = ownChannel(userId, asked);
		String redirect = redirect(request.getRedirectUri());
		VideoChannelConnectDto answer = new VideoChannelConnectDto();
		answer.setId(id);
		GoogleApp app = googleApp();
		if (!cipher.isConfigured() || app == null) {
			answer.setNote(cipher.isConfigured() ? NOTE_CONNECT_NOT_SET_UP : NOTE_CONNECT_NO_KEY);
			return answer;
		}
		answer.setUrl(youtube.consentUrl(app.clientId(), redirect, newState(cipher, clock, random, STATE_MARK, userId, id)));
		return answer;
	}

	// A state for Google's page: the mark in clear, then the encrypted mark, user, channel, end time and one-time word.
	static String newState(SettingsCipher cipher, Clock clock, SecureRandom random, String mark, String userId, String id) {
		byte[] nonce = new byte[NONCE_BYTES];
		random.nextBytes(nonce);
		String plain = String.join(STATE_SEPARATOR, mark, userId, id, String.valueOf(Instant.now(clock).plus(CONNECT_LIFE).toEpochMilli()), Base64.getUrlEncoder().withoutPadding().encodeToString(nonce));
		return mark + "." + cipher.encrypt(plain);
	}

	@Override
	public VideoChannelsDto connectYoutubeFinish(VideoChannelConnectDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		String userId = RequestHeaderUtil.getUserId();
		if (request == null || blank(request.getCode()) || blank(request.getState()) || request.getCode().length() > WealthServiceConstants.GMAIL_CODE_MAX_LENGTH
				|| request.getState().length() > WealthServiceConstants.GMAIL_CODE_MAX_LENGTH) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String redirect = redirect(request.getRedirectUri());
		String[] state = state(userId, request.getState());
		VideoChannelDto channel = state == null ? null : dao.findByUser(userId).stream().filter(one -> one.getId().equals(state[2])).findFirst().orElse(null);
		// The state works once: a second use of the same one is refused, also while the first is still being finished.
		if (channel == null || rateLimiter == null || !rateLimiter.attempt(CONNECT_ONCE + state[4], 1, CONNECT_LIFE.toSeconds())) {
			return read(userId, null, NOTE_CONNECT_ENDED);
		}
		GoogleApp app = googleApp();
		if (!cipher.isConfigured() || app == null) {
			return read(userId, null, cipher.isConfigured() ? NOTE_CONNECT_NOT_SET_UP : NOTE_CONNECT_NO_KEY);
		}
		YoutubeClient.Granted granted;
		try {
			granted = youtube.exchange(app.clientId(), app.clientSecret(), redirect, request.getCode());
		} catch (ExternalApiException e) {
			LOGGER.warn("A YouTube connect was not completed by Google (" + e.code() + ")");
			return read(userId, null, passing(e) ? NOTE_CONNECT_UNSURE : NOTE_CONNECT_GOOGLE);
		}
		if (blank(granted.refreshToken())) {
			return read(userId, null, NOTE_CONNECT_NO_KEEP);
		}
		String rights = rights(granted.scope());
		if (rights == null || !Arrays.asList(rights.split(" ")).contains(RIGHT_UPLOAD)) {
			return read(userId, null, NOTE_CONNECT_NO_UPLOAD);
		}
		YoutubeClient.OwnChannel own;
		try {
			own = youtube.ownChannel(granted.token());
		} catch (ExternalApiException e) {
			LOGGER.warn("YouTube did not name the channel of a connect (" + e.code() + ")");
			return read(userId, null, e.code() == Code.CONFIG_ERROR ? NOTE_CONNECT_API_OFF : passing(e) ? NOTE_CONNECT_UNSURE : NOTE_CONNECT_YOUTUBE);
		}
		if (own == null || !YOUTUBE_CHANNEL.matcher(own.id()).matches()) {
			return read(userId, null, NOTE_CONNECT_NO_CHANNEL);
		}
		if (!blank(channel.getYoutubeChannelId()) && !channel.getYoutubeChannelId().equals(own.id())) {
			return read(userId, null, String.format(NOTE_CONNECT_OTHER_CHANNEL, named(own.title())));
		}
		String sealed = cipher.encrypt(JSON.createObjectNode().put("clientId", app.clientId()).put("clientSecret", app.clientSecret()).put("refreshToken", granted.refreshToken()).toString());
		if (!dao.saveConnect(userId, channel.getId(), own.id(), sealed, rights)) {
			return read(userId, null, NOTE_CONNECT_TAKEN);
		}
		return read(userId, channel.getId(), String.format(NOTE_CONNECTED, named(own.title())));
	}

	// The Google client the app has saved (the one Gmail uses); the secret stays out of any text made from the record.
	record GoogleApp(String clientId, String clientSecret) {

		@Override
		public String toString() {
			return "GoogleApp";
		}
	}

	// YouTube's own Google client when one is saved, else the one Gmail uses; null when neither is saved or readable on this server.
	private GoogleApp googleApp() {
		return googleApp(commonDao, cipher);
	}

	static GoogleApp googleApp(IfWealthCommonConnectionDao commonDao, SettingsCipher cipher) {
		GoogleApp own = googleApp(commonDao, cipher, WealthServiceConstants.YOUTUBE_APP);
		return own != null ? own : googleApp(commonDao, cipher, WealthServiceConstants.GMAIL_APP);
	}

	private static GoogleApp googleApp(IfWealthCommonConnectionDao commonDao, SettingsCipher cipher, String provider) {
		WealthCommonConnectionEntity saved = commonDao == null ? null : commonDao.find(provider);
		String plain = saved == null ? null : cipher.decrypt(saved.getCredentialEnc());
		try {
			JsonNode node = plain == null ? null : JSON.readTree(plain);
			return node == null || node.path("clientId").asText("").isBlank() || node.path("clientSecret").asText("").isBlank() ? null
					: new GoogleApp(node.path("clientId").asText(), node.path("clientSecret").asText());
		} catch (JsonProcessingException e) {
			return null;
		}
	}

	// The parts of a state this server made for this user that has not ended (mark, user, channel, end, one-time word); else null.
	private String[] state(String userId, String state) {
		return state(cipher, clock, STATE_MARK, userId, state);
	}

	static String[] state(SettingsCipher cipher, Clock clock, String mark, String userId, String state) {
		String prefix = mark + ".";
		String plain = state.startsWith(prefix) ? cipher.decrypt(state.substring(prefix.length())) : null;
		String[] parts = plain == null ? new String[0] : plain.split(Pattern.quote(STATE_SEPARATOR));
		if (parts.length != STATE_PARTS || !mark.equals(parts[0]) || !parts[1].equals(userId) || parts[2].length() != ID_LENGTH || parts[4].isBlank()) {
			return null;
		}
		try {
			return Instant.now(clock).toEpochMilli() > Long.parseLong(parts[3]) ? null : parts;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	// The return address of the app's Google client: https (http on this machine), the one callback path, no query, fragment or login part.
	static String redirect(String value) {
		String uri = value == null ? "" : value.trim();
		try {
			URI parsed = uri.isEmpty() || uri.length() > WealthServiceConstants.GMAIL_REDIRECT_MAX_LENGTH || CONTROL.matcher(uri).find() ? null : new URI(uri);
			String host = parsed == null ? null : parsed.getHost();
			boolean local = "localhost".equals(host) || "127.0.0.1".equals(host);
			if (host != null && ("https".equals(parsed.getScheme()) || "http".equals(parsed.getScheme()) && local) && parsed.getRawQuery() == null && parsed.getRawFragment() == null
					&& parsed.getRawUserInfo() == null && WealthServiceConstants.GMAIL_CALLBACK_PATH.equals(parsed.getPath())) {
				return uri;
			}
		} catch (URISyntaxException e) {
			// Refused below.
		}
		throw new KarthiException(BaseError.INVALID_REQUEST);
	}

	// A failure that may pass by itself: Google was slow, away or over a limit.
	static boolean passing(ExternalApiException e) {
		return e.code() == Code.SLOW_DOWN || e.code() == Code.TIMEOUT || e.code() == Code.UNREACHABLE || e.code() == Code.REMOTE_ERROR;
	}

	// A channel's name from YouTube as one short line for a note.
	static String named(String title) {
		String line = title == null ? "" : CONTROL.matcher(title).replaceAll(" ").trim();
		return line.isEmpty() ? "no name" : line.length() > TITLE_MAX ? line.substring(0, TITLE_MAX) : line;
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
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
			if (blog != null) {
				blog.checkDue(now);
			}
			if (blogSeo != null) {
				blogSeo.runDue(now);
			}
		});
	}

	// The id asked for, when it is one of the user's own channels; anything else is refused.
	private String ownChannel(String userId, VideoChannelDto request) {
		return ownChannelRow(userId, request).getId();
	}

	// The same check, giving the channel as it is stored.
	private VideoChannelDto ownChannelRow(String userId, VideoChannelDto request) {
		return ownChannelRow(dao, userId, request);
	}

	static VideoChannelDto ownChannelRow(IfWealthVideoChannelDao dao, String userId, VideoChannelDto request) {
		String id = request == null || request.getId() == null ? "" : request.getId().trim();
		if (id.length() != ID_LENGTH) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return dao.findByUser(userId).stream().filter(one -> one.getId().equals(id)).findFirst().orElseThrow(() -> new KarthiException(BaseError.INVALID_REQUEST));
	}

	// What a removal would delete, in words; a key line is only there when the channel has such keys.
	private static String removalNote(String title, long[] load) {
		return String.format(NOTE_REMOVE_WHAT, title, counted(load[0], "idea", "ideas"), counted(load[1], "guide version", "guide versions"), counted(load[2], "upload record", "upload records"))
				+ (load[3] == 1 ? NOTE_REMOVE_OWN_KEY : load[3] > 1 ? String.format(NOTE_REMOVE_OWN_KEYS, load[3]) : "")
				+ (load[4] == 1 ? NOTE_REMOVE_SHARED_KEY : load[4] > 1 ? String.format(NOTE_REMOVE_SHARED_KEYS, load[4]) : "")
				+ NOTE_REMOVE_YOUTUBE + (load[5] == 1 ? NOTE_REMOVE_OLDEST : "");
	}

	private static String counted(long count, String one, String many) {
		return count + " " + (count == 1 ? one : many);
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
			dao.saveSigninCheck(id, SIGNIN_OK, withNumbers(rights(access.scope()), signin));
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

	// The word "numbers" is added only while Google accepts the sign-in's own numbers part for the numbers, and left out when Google refuses that part.
	// null = keep the saved words: Google named no rights, or could not be asked about the numbers part just now.
	private String withNumbers(String rights, JsonNode signin) {
		String own = signin.path(NUMBERS_TOKEN).asText("");
		if (rights == null || own.isBlank() || Arrays.asList(rights.split(" ")).contains(RIGHT_NUMBERS)) {
			return rights;
		}
		try {
			String granted = rights(youtube.access(signin.path("clientId").asText(""), signin.path("clientSecret").asText(""), own).scope());
			if (granted == null) {
				return null;
			}
			return Arrays.asList(granted.split(" ")).contains(RIGHT_NUMBERS) ? (rights + " " + RIGHT_NUMBERS).trim() : rights;
		} catch (ExternalApiException e) {
			if (e.code() == Code.AUTH_REFUSED) {
				return rights;
			}
			LOGGER.warn("The numbers part of a channel's YouTube sign-in could not be checked (" + e.code() + ")");
			return null;
		}
	}

	// The kept sign-in: clientId, clientSecret and refreshToken as JSON (numbersRefreshToken may be with them); null when it is not that.
	static JsonNode signin(String plain) {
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
		List<String> countries = new ArrayList<>(new LinkedHashSet<>(request.getCountries()));
		if (id != null && id.length() != ID_LENGTH || title.isEmpty() || title.length() > TITLE_MAX || topic.length() > TOPIC_MAX || descriptionLine.length() > LINE_MAX
				|| languages.isEmpty() || !LANGUAGES.containsAll(languages) || countries.stream().anyMatch(code -> code == null || !COUNTRIES.contains(code)) || !time(request.getLongTime()) || !time(request.getShortTime())) {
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
		clean.setCartoon(request.isCartoon());
		clean.setCountries(countries);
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

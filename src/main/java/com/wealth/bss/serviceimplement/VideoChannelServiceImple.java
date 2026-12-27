package com.wealth.bss.serviceimplement;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoChannelService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class VideoChannelServiceImple implements IfVideoChannelService {

	static final String NOTE_NAME_TAKEN = "You already have a channel with this name.";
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
	private final Clock clock;

	@Autowired
	public VideoChannelServiceImple(IfWealthVideoChannelDao dao, IfRequestContextService requestContextService) {
		this(dao, requestContextService, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	VideoChannelServiceImple(IfWealthVideoChannelDao dao, IfRequestContextService requestContextService, Clock clock) {
		this.dao = dao;
		this.requestContextService = requestContextService;
		this.clock = clock;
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

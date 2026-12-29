package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoGuideDao;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoGuideService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoGuideDto;
import com.wealth.common.model.dto.videoideas.VideoGuidesDto;

class VideoGuideServiceImpleTest {

	private static final String FIRST = "11111111-1111-1111-1111-111111111111";
	private static final String SECOND = "22222222-2222-2222-2222-222222222222";
	private static final String OTHER = "99999999-9999-9999-9999-999999999999";

	// The guides as a small table in memory: channel + kind to its versions, oldest first.
	private static final class Guides implements IfWealthVideoGuideDao {

		final Map<String, List<VideoGuideDto>> rows = new LinkedHashMap<>();
		String source;
		String userName = "Karthi";

		private List<VideoGuideDto> of(String channelId, String kind) {
			return rows.computeIfAbsent(channelId + "/" + kind, key -> new ArrayList<>());
		}

		private VideoGuideDto add(String channelId, String kind, int version, String body, String savedBy) {
			VideoGuideDto guide = new VideoGuideDto();
			guide.setChannelId(channelId);
			guide.setKind(kind);
			guide.setVersion(version);
			guide.setBody(body);
			guide.setSavedBy(savedBy);
			of(channelId, kind).add(guide);
			return guide;
		}

		@Override
		public List<VideoGuideDto> findCurrent(String channelId) {
			List<VideoGuideDto> current = new ArrayList<>();
			rows.forEach((key, versions) -> {
				if (key.startsWith(channelId + "/") && !versions.isEmpty()) {
					current.add(versions.get(versions.size() - 1));
				}
			});
			// As the database gives them: by kind, not in the order of the screen.
			current.sort(Comparator.comparing(VideoGuideDto::getKind));
			return current;
		}

		@Override
		public List<VideoGuideDto> findVersions(String channelId, String kind) {
			List<VideoGuideDto> versions = new ArrayList<>(of(channelId, kind));
			versions.sort(Comparator.comparing(VideoGuideDto::getVersion).reversed());
			return versions;
		}

		@Override
		public VideoGuideDto findVersion(String channelId, String kind, int version) {
			return of(channelId, kind).stream().filter(guide -> guide.getVersion() == version).findFirst().orElse(null);
		}

		@Override
		public int insertNext(String channelId, String kind, String body, String savedBy) {
			return add(channelId, kind, of(channelId, kind).size() + 1, body, savedBy).getVersion();
		}

		@Override
		public void insertFirst(String channelId, String kind, String body, String savedBy) {
			if (of(channelId, kind).isEmpty()) {
				add(channelId, kind, 1, body, savedBy);
			}
		}

		@Override
		public String findSourceChannel(String userId, String channelId) {
			return source;
		}

		@Override
		public String findUserName(String userId) {
			return userName;
		}
	}

	private Guides dao;
	private IfWealthVideoChannelDao channelDao;
	private IfRequestContextService context;
	private VideoGuideServiceImple service;

	@BeforeEach
	void setUp() {
		dao = new Guides();
		channelDao = mock(IfWealthVideoChannelDao.class);
		context = mock(IfRequestContextService.class);
		when(channelDao.findByUser(any())).thenReturn(List.of(channel(FIRST), channel(SECOND)));
		service = new VideoGuideServiceImple(dao, channelDao, context, Clock.fixed(Instant.parse("2026-12-28T04:30:00Z"), ZoneId.of("Asia/Kolkata")));
	}

	private static VideoChannelDto channel(String id) {
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(id);
		channel.setTitle("Channel " + id.charAt(0));
		return channel;
	}

	private static VideoGuideDto asked(String channelId, String kind, String body, Integer version) {
		VideoGuideDto request = new VideoGuideDto();
		request.setChannelId(channelId);
		request.setKind(kind);
		request.setBody(body);
		request.setVersion(version);
		return request;
	}

	private void fill(String channelId) {
		for (String kind : VideoGuideServiceImple.KINDS) {
			dao.add(channelId, kind, 1, "the " + kind + " text", "Karthi");
		}
	}

	@Test
	void theGuidesAreForAdminsOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu("video-ideas");
		assertThrows(KarthiException.class, () -> service.view(asked(FIRST, null, null, null)));
		assertThrows(KarthiException.class, () -> service.save(asked(FIRST, "seo", "new", null)));
		assertThrows(KarthiException.class, () -> service.restore(asked(FIRST, "seo", null, 1)));
		assertTrue(dao.rows.isEmpty());
	}

	@Test
	void theScreenShowsTheGuidesInItsOwnOrder() {
		fill(FIRST);
		VideoGuidesDto view = service.view(asked(FIRST, null, null, null));
		assertEquals(List.of("creator", "seo", "viewer_test", "lessons", "restrictions", "cartoon"), view.getGuides().stream().map(VideoGuideDto::getKind).toList());
		assertEquals("the seo text", view.getGuides().get(1).getBody());
		assertTrue(view.getVersions().isEmpty());
		assertEquals(FIRST, view.getChannelId());
		assertNull(view.getNote());
	}

	@Test
	void withNoChannelAskedForTheFirstOneIsShown() {
		fill(FIRST);
		assertEquals(FIRST, service.view(null).getChannelId());
		assertEquals(FIRST, service.view(asked(" ", null, null, null)).getChannelId());
	}

	@Test
	void aUserWithoutAChannelIsToldToAddOne() {
		when(channelDao.findByUser(any())).thenReturn(List.of());
		VideoGuidesDto view = service.view(null);
		assertEquals(VideoGuideServiceImple.NOTE_NO_CHANNEL, view.getNote());
		assertTrue(view.getGuides().isEmpty());
		assertTrue(dao.rows.isEmpty());
	}

	@Test
	void anotherUsersChannelAndAnUnknownKindAreRefused() {
		assertThrows(KarthiException.class, () -> service.view(asked(OTHER, null, null, null)));
		assertThrows(KarthiException.class, () -> service.view(asked(FIRST, "money", null, null)));
		assertThrows(KarthiException.class, () -> service.save(asked(OTHER, "seo", "new", null)));
		assertThrows(KarthiException.class, () -> service.save(asked(null, "seo", "new", null)));
		assertThrows(KarthiException.class, () -> service.save(asked(FIRST, null, "new", null)));
		assertThrows(KarthiException.class, () -> service.save(null));
		assertThrows(KarthiException.class, () -> service.restore(asked(FIRST, "seo", null, null)));
		assertThrows(KarthiException.class, () -> service.restore(asked(FIRST, "seo", null, 0)));
		assertTrue(dao.rows.isEmpty());
	}

	@Test
	void aNewChannelStartsWithACopyOfTheUsersOldestGuides() {
		fill(FIRST);
		dao.source = FIRST;
		List<VideoGuideDto> started = service.current("user", SECOND);
		assertEquals(6, started.size());
		assertEquals("the creator text", started.get(0).getBody());
		// Lessons are not copied: the new channel starts with the app's starter text.
		assertEquals(VideoGuideServiceImple.STARTERS.get("lessons"), started.get(3).getBody());
		assertTrue(started.stream().allMatch(guide -> guide.getVersion() == 1 && VideoGuideServiceImple.BY_APP.equals(guide.getSavedBy())));
		// The first channel's own guides are untouched.
		assertEquals(1, dao.of(FIRST, "seo").size());
	}

	@Test
	void whatTheOldestChannelLacksIsTheAppsStarterText() {
		dao.add(FIRST, "seo", 3, "my seo rules", "Karthi");
		dao.source = FIRST;
		List<VideoGuideDto> started = service.current("user", SECOND);
		assertEquals("my seo rules", started.get(1).getBody());
		assertEquals(VideoGuideServiceImple.STARTERS.get("creator"), started.get(0).getBody());
		assertEquals(VideoGuideServiceImple.STARTERS.get("lessons"), started.get(3).getBody());
	}

	@Test
	void withNothingToCopyAChannelGetsTheStarterTexts() {
		List<VideoGuideDto> started = service.view(asked(FIRST, null, null, null)).getGuides();
		assertEquals(6, started.size());
		for (VideoGuideDto guide : started) {
			assertEquals(VideoGuideServiceImple.STARTERS.get(guide.getKind()), guide.getBody());
			assertFalse(guide.getBody().isBlank());
			assertTrue(guide.getBody().length() < VideoGuideServiceImple.BODY_MAX);
		}
	}

	@Test
	void aChannelThatHasSomeGuidesKeepsThemAndCopiesNothing() {
		dao.add(SECOND, "creator", 2, "second's own creator guide", "Karthi");
		fill(FIRST);
		dao.source = FIRST;
		List<VideoGuideDto> guides = service.current("user", SECOND);
		assertEquals("second's own creator guide", guides.get(0).getBody());
		assertEquals(2, guides.get(0).getVersion());
		assertEquals(VideoGuideServiceImple.STARTERS.get("seo"), guides.get(1).getBody());
	}

	@Test
	void aSaveMakesANewVersionUnderTheUsersName() {
		fill(FIRST);
		VideoGuidesDto view = service.save(asked(FIRST, "seo", "better seo rules\r\nline two\r", null));
		assertNull(view.getNote());
		assertEquals("better seo rules\nline two\n", view.getGuides().get(1).getBody());
		assertEquals(2, view.getGuides().get(1).getVersion());
		assertEquals("Karthi", view.getGuides().get(1).getSavedBy());
		assertEquals(List.of(2, 1), view.getVersions().stream().map(VideoGuideDto::getVersion).toList());
		// The older version is kept.
		assertEquals("the seo text", dao.findVersion(FIRST, "seo", 1).getBody());
	}

	@Test
	void aUserWithoutANameIsSavedAsTheOwner() {
		fill(FIRST);
		dao.userName = " ";
		assertEquals(VideoGuideServiceImple.BY_OWNER, service.save(asked(FIRST, "seo", "x", null)).getGuides().get(1).getSavedBy());
		dao.userName = null;
		assertEquals(VideoGuideServiceImple.BY_OWNER, service.save(asked(FIRST, "seo", "y", null)).getGuides().get(1).getSavedBy());
	}

	@Test
	void aSaveThatChangesNothingOrIsEmptyOrTooLongIsNotSaved() {
		fill(FIRST);
		assertEquals(VideoGuideServiceImple.NOTE_UNCHANGED, service.save(asked(FIRST, "seo", "the seo text", null)).getNote());
		assertEquals(VideoGuideServiceImple.NOTE_EMPTY, service.save(asked(FIRST, "seo", " \n ", null)).getNote());
		assertEquals(VideoGuideServiceImple.NOTE_EMPTY, service.save(asked(FIRST, "seo", null, null)).getNote());
		assertEquals(VideoGuideServiceImple.NOTE_TOO_LONG, service.save(asked(FIRST, "seo", "x".repeat(VideoGuideServiceImple.BODY_MAX + 1), null)).getNote());
		assertEquals(1, dao.of(FIRST, "seo").size());
		assertNull(service.save(asked(FIRST, "seo", "x".repeat(VideoGuideServiceImple.BODY_MAX), null)).getNote());
	}

	@Test
	void puttingAnOlderVersionBackSavesItsTextAsANewVersion() {
		fill(FIRST);
		service.save(asked(FIRST, "creator", "second try", null));
		VideoGuidesDto view = service.restore(asked(FIRST, "creator", null, 1));
		assertNull(view.getNote());
		assertEquals("the creator text", view.getGuides().get(0).getBody());
		assertEquals(3, view.getGuides().get(0).getVersion());
		assertEquals(3, view.getVersions().size());
		assertEquals("second try", dao.findVersion(FIRST, "creator", 2).getBody());
	}

	@Test
	void aVersionThatIsNotThereOrIsInUseIsNotPutBack() {
		fill(FIRST);
		assertEquals(VideoGuideServiceImple.NOTE_VERSION_GONE, service.restore(asked(FIRST, "creator", null, 7)).getNote());
		assertEquals(VideoGuideServiceImple.NOTE_ALREADY_IN_USE, service.restore(asked(FIRST, "creator", null, 1)).getNote());
		assertEquals(1, dao.of(FIRST, "creator").size());
	}

	@Test
	void theVersionsOfTheKindAskedForAreListedNewestFirst() {
		fill(FIRST);
		service.save(asked(FIRST, "lessons", "two", null));
		service.save(asked(FIRST, "lessons", "three", null));
		assertEquals(List.of(3, 2, 1), service.view(asked(FIRST, "lessons", null, null)).getVersions().stream().map(VideoGuideDto::getVersion).toList());
	}

	@Test
	void aLessonIsAddedAsADatedLineUnderTheKeysName() {
		fill(FIRST);
		IfVideoGuideService.Lesson lesson = service.addLesson("user", FIRST, "Claude on the laptop", "  Titles with a\nquestion were watched\tlonger. ");
		assertEquals(2, lesson.version());
		assertNull(lesson.note());
		VideoGuideDto now = dao.findVersion(FIRST, "lessons", 2);
		assertEquals("the lessons text\n- 2026-12-28 (Claude on the laptop): Titles with a question were watched longer.\n", now.getBody());
		assertEquals("Claude on the laptop", now.getSavedBy());
		assertEquals(3, service.addLesson("user", FIRST, "Claude on the laptop", "Second lesson").version());
		assertTrue(dao.findVersion(FIRST, "lessons", 3).getBody().endsWith("longer.\n- 2026-12-28 (Claude on the laptop): Second lesson\n"));
	}

	@Test
	void aLessonOnAChannelWithoutGuidesStartsFromTheStarterText() {
		assertEquals(2, service.addLesson("user", FIRST, "key", "A lesson").version());
		assertTrue(dao.findVersion(FIRST, "lessons", 2).getBody().startsWith(VideoGuideServiceImple.STARTERS.get("lessons").stripTrailing() + "\n- 2026-12-28 (key): A lesson"));
	}

	@Test
	void aLessonWithoutTextOrTooLongOrForAFullGuideIsRefused() {
		fill(FIRST);
		assertEquals(VideoGuideServiceImple.NOTE_LESSON_TEXT, service.addLesson("user", FIRST, "key", null).note());
		assertEquals(VideoGuideServiceImple.NOTE_LESSON_TEXT, service.addLesson("user", FIRST, "key", " \n ").note());
		assertEquals(VideoGuideServiceImple.NOTE_LESSON_TEXT, service.addLesson("user", FIRST, "key", "x".repeat(VideoGuideServiceImple.LESSON_MAX + 1)).note());
		assertEquals(2, service.addLesson("user", FIRST, "key", "x".repeat(VideoGuideServiceImple.LESSON_MAX)).version());
		dao.add(FIRST, "lessons", 3, "y".repeat(VideoGuideServiceImple.BODY_MAX - 10), "Karthi");
		IfVideoGuideService.Lesson full = service.addLesson("user", FIRST, "key", "one more");
		assertNull(full.version());
		assertEquals(VideoGuideServiceImple.NOTE_LESSONS_FULL, full.note());
		assertEquals(3, dao.of(FIRST, "lessons").size());
	}
}

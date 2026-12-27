package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;
import com.wealth.common.model.dto.videoideas.VideoChannelsDto;

class VideoChannelServiceImpleTest {

	private static final String MINE = "11111111-1111-1111-1111-111111111111";
	private static final String OTHER = "22222222-2222-2222-2222-222222222222";
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

	private IfWealthVideoChannelDao dao;
	private IfRequestContextService context;
	private VideoChannelServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthVideoChannelDao.class);
		context = mock(IfRequestContextService.class);
		when(dao.findByUser(any())).thenReturn(List.of(stored(MINE, "Rupee Basics")));
		when(dao.findCards(any(), any())).thenReturn(List.of(stored(MINE, "Rupee Basics")));
		service = new VideoChannelServiceImple(dao, context, Clock.fixed(Instant.parse("2026-12-27T10:00:00Z"), ZoneId.of("Asia/Kolkata")));
	}

	@Test
	void theListIsForAdminsOnly() {
		doThrow(new KarthiException(BaseError.INVALID_REQUEST)).when(context).requireAdmin();
		assertThrows(KarthiException.class, () -> service.list());
		assertThrows(KarthiException.class, () -> service.save(asked(null, "Tamil Kitchen")));
		verifyNoInteractions(dao);
	}

	@Test
	void theListReadsTheCardsFromToday() {
		VideoChannelsDto view = service.list();
		assertEquals(1, view.getChannels().size());
		assertNull(view.getNote());
		assertNull(view.getSavedId());
		verify(dao).findCards(null, TODAY);
	}

	@Test
	void aNewChannelIsStoredCleanedAndItsIdComesBack() {
		when(dao.insert(any(), any())).thenReturn(OTHER);
		VideoChannelDto request = asked(null, "  Tamil   Kitchen ");
		request.setTopic(" Home <b>cooking</b> ");
		request.setSearchWords(Arrays.asList(" Sambar  Recipe ", "sambar recipe", "dosa"));
		request.setLongDays(Arrays.asList(7, 2, 7));
		request.setLanguages(Arrays.asList("ta", "ta"));
		VideoChannelsDto view = service.save(request);
		assertEquals(OTHER, view.getSavedId());
		assertNull(view.getNote());
		ArgumentCaptor<VideoChannelDto> saved = ArgumentCaptor.forClass(VideoChannelDto.class);
		verify(dao).insert(any(), saved.capture());
		assertEquals("Tamil Kitchen", saved.getValue().getTitle());
		assertEquals("Home cooking", saved.getValue().getTopic());
		assertEquals(List.of("sambar recipe", "dosa"), saved.getValue().getSearchWords());
		assertEquals(List.of(2, 7), saved.getValue().getLongDays());
		assertEquals(List.of("ta"), saved.getValue().getLanguages());
		verify(dao, never()).update(any(), any());
	}

	@Test
	void aNameTheUserAlreadyHasIsNotSavedTwice() {
		VideoChannelsDto view = service.save(asked(null, "rupee basics"));
		assertEquals(VideoChannelServiceImple.NOTE_NAME_TAKEN, view.getNote());
		assertNull(view.getSavedId());
		verify(dao, never()).insert(any(), any());
	}

	@Test
	void aChannelKeepsItsOwnNameOnSave() {
		when(dao.update(any(), any())).thenReturn(true);
		VideoChannelDto request = asked(MINE, "Rupee Basics");
		request.setActive(false);
		VideoChannelsDto view = service.save(request);
		assertEquals(MINE, view.getSavedId());
		ArgumentCaptor<VideoChannelDto> saved = ArgumentCaptor.forClass(VideoChannelDto.class);
		verify(dao).update(any(), saved.capture());
		assertFalse(saved.getValue().isActive());
		verify(dao, never()).insert(any(), any());
	}

	@Test
	void anotherUsersChannelIsRefused() {
		assertThrows(KarthiException.class, () -> service.save(asked(OTHER, "Tamil Kitchen")));
		verify(dao, never()).update(any(), any());
	}

	@Test
	void theEleventhChannelIsNotAdded() {
		List<VideoChannelDto> ten = new ArrayList<>();
		for (int i = 0; i < VideoChannelServiceImple.CHANNELS_MAX; i++) {
			ten.add(stored(MINE.substring(0, 35) + i, "Channel " + i));
		}
		when(dao.findByUser(any())).thenReturn(ten);
		VideoChannelsDto view = service.save(asked(null, "One more"));
		assertEquals(VideoChannelServiceImple.NOTE_TOO_MANY, view.getNote());
		verify(dao, never()).insert(any(), any());
	}

	@Test
	void settingsThatAreNotValidAreRefused() {
		refused(request -> request.setTitle("  "));
		refused(request -> request.setTitle("x".repeat(81)));
		refused(request -> request.setTopic("x".repeat(201)));
		refused(request -> request.setDescriptionLine("x".repeat(201)));
		refused(request -> request.setLanguages(Collections.emptyList()));
		refused(request -> request.setLanguages(List.of("ta", "fr")));
		refused(request -> request.setLongTime("25:00"));
		refused(request -> request.setShortTime(null));
		refused(request -> request.setLongDays(Collections.emptyList()));
		refused(request -> request.setShortDays(List.of(0)));
		refused(request -> request.setShortDays(Arrays.asList(3, null)));
		refused(request -> request.setSearchWords(List.of("ppf; drop")));
		refused(request -> request.setSearchWords(List.of("a")));
		refused(request -> request.setId("not-an-id"));
		List<String> many = new ArrayList<>();
		for (int i = 0; i < 25; i++) {
			many.add("word " + i);
		}
		refused(request -> request.setSearchWords(many));
		verify(dao, never()).insert(any(), any());
		verify(dao, never()).update(any(), any());
	}

	@Test
	void aChannelThatWentAwayLeavesNoSavedId() {
		when(dao.update(any(), any())).thenReturn(false);
		assertNull(service.save(asked(MINE, "Rupee Basics")).getSavedId());
		assertTrue(service.save(asked(MINE, "Rupee Basics")).getChannels().size() == 1);
	}

	private void refused(Consumer<VideoChannelDto> change) {
		VideoChannelDto request = asked(null, "Tamil Kitchen");
		change.accept(request);
		assertThrows(KarthiException.class, () -> service.save(request));
	}

	private static VideoChannelDto asked(String id, String title) {
		VideoChannelDto channel = stored(id, title);
		channel.setTopic("Home cooking");
		channel.setDescriptionLine("Made at home.");
		return channel;
	}

	private static VideoChannelDto stored(String id, String title) {
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(id);
		channel.setTitle(title);
		channel.setLanguages(List.of("ta", "en"));
		channel.setLongDays(List.of(2, 5));
		channel.setShortDays(List.of(3, 6));
		channel.setLongTime("17:00");
		channel.setShortTime("18:00");
		channel.setActive(true);
		return channel;
	}
}

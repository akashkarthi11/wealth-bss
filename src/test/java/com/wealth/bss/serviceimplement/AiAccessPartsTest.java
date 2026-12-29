package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import com.wealth.bss.common.model.dao.IfWealthAiKeyDao;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoIdeaDao;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.serviceinterface.IfAiUploadService;
import com.wealth.bss.serviceinterface.IfChannelReportService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.bss.serviceinterface.IfVideoGuideService;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

// The access service as Spring builds it: the parts that answer further calls (uploads, blog) come as a list. Everything here is made up.
class AiAccessPartsTest {

	private static final String CHANNEL = "11111111-1111-1111-1111-111111111111";
	private static final String SHOWN = "wk_" + "A".repeat(43);

	private IfWealthAiKeyDao dao;
	private ObjectProvider<IfAiUploadService> provider;
	private IfAiUploadService uploads;
	private IfAiUploadService blog;
	private AiAccessServiceImple service;

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() {
		dao = mock(IfWealthAiKeyDao.class);
		IfWealthVideoChannelDao channelDao = mock(IfWealthVideoChannelDao.class);
		LoginRateLimiter rateLimiter = mock(LoginRateLimiter.class);
		provider = mock(ObjectProvider.class);
		uploads = mock(IfAiUploadService.class);
		blog = mock(IfAiUploadService.class);
		when(rateLimiter.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
		VideoChannelDto channel = new VideoChannelDto();
		channel.setId(CHANNEL);
		channel.setTitle("Made-up channel");
		channel.setActive(true);
		when(channelDao.findByUser(any())).thenReturn(List.of(channel));
		when(dao.findByHash(SmsServiceImple.hashOf(SHOWN))).thenReturn(new IfWealthAiKeyDao.Key("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb", "Made-up key", true, List.of(), false, true, "admin"));
		when(uploads.handles("claim")).thenReturn(true);
		when(uploads.help()).thenReturn(List.of(Map.of("call", "claim", "does", "Takes an idea.", "send", "ideaId", "returns", "claim")));
		when(blog.handles("blog-save")).thenReturn(true);
		when(blog.help()).thenReturn(List.of(Map.of("call", "blog-save", "does", "Saves a post.", "send", "data", "returns", "saved")));
		IfRequestContextService context = mock(IfRequestContextService.class);
		when(context.roleHasMenu("admin", "video-ideas")).thenReturn(true);
		service = new AiAccessServiceImple(dao, channelDao, mock(IfWealthVideoIdeaDao.class), mock(IfVideoGuideService.class), mock(IfChannelReportService.class), provider,
				context, rateLimiter);
	}

	private static AiCallRequestDto asked(String call) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setKey(SHOWN);
		request.setCall(call);
		request.setChannelId(CHANNEL);
		return request;
	}

	private static AiCallResultDto done(String note) {
		AiCallResultDto result = new AiCallResultDto();
		result.setOk(true);
		result.setNote(note);
		return result;
	}

	@Test
	void aCallGoesToThePartThatHandlesItAndIsLogged() {
		when(provider.orderedStream()).thenAnswer(asked -> Stream.of(uploads, blog));
		when(blog.handle(any(), any())).thenReturn(done("New blog post saved: made-up"));
		AiCallResultDto result = service.call(asked("blog-save"));
		assertTrue(result.isOk());
		assertEquals("ok", result.getCode());
		assertEquals("blog-save", result.getCall());
		verify(uploads, never()).handle(any(), any());
		verify(dao).insertCall(anyString(), eq(CHANNEL), any(), eq("blog-save"), eq(true), eq("New blog post saved: made-up"));
		when(uploads.handle(any(), any())).thenReturn(done("The idea is yours to make."));
		assertTrue(service.call(asked("claim")).isOk());
		assertEquals("unknown_call", service.call(asked("no-such-call")).getCode());
	}

	@Test
	@SuppressWarnings("unchecked")
	void startListsTheCallsOfEveryPartInOrder() {
		when(provider.orderedStream()).thenAnswer(asked -> Stream.of(uploads, blog));
		List<Map<String, String>> calls = (List<Map<String, String>>) service.call(asked("start")).getData().get("calls");
		List<String> names = new ArrayList<>(calls.stream().map(one -> one.get("call")).toList());
		assertEquals(List.of("claim", "blog-save"), names.subList(names.size() - 2, names.size()));
	}

	@Test
	void oneOrNoPartWorksToo() {
		when(provider.orderedStream()).thenAnswer(asked -> Stream.of(blog));
		when(blog.handle(any(), any())).thenReturn(done("saved"));
		assertTrue(service.call(asked("blog-save")).isOk());
		assertEquals("unknown_call", service.call(asked("claim")).getCode());
		when(provider.orderedStream()).thenAnswer(asked -> Stream.empty());
		AiCallResultDto none = service.call(asked("blog-save"));
		assertFalse(none.isOk());
		assertEquals("unknown_call", none.getCode());
	}
}

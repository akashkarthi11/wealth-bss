package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthPasskeyDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.entity.WealthPasskeyEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfCustomerUserService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.passkey.PasskeyFinishRequestDto;
import com.wealth.common.model.dto.passkey.PasskeyListDto;
import com.wealth.common.model.dto.passkey.PasskeyStartDto;
import com.wealth.common.model.dto.passkey.PasskeyStartRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class PasskeyServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String ORIGIN = "https://wealthapp-pro.vercel.app";
	private static final String CHALLENGE = "22222222-2222-2222-2222-222222222222";

	private IfWealthPasskeyDao passkeyDao;
	private IfWealthUserDao userDao;
	private IfNexusCacheService cache;
	private IfCustomerUserService customerUserService;
	private LoginRateLimiter limiter;
	private PasskeyServiceImple service;

	@BeforeEach
	void setUp() {
		passkeyDao = mock(IfWealthPasskeyDao.class);
		userDao = mock(IfWealthUserDao.class);
		cache = mock(IfNexusCacheService.class);
		customerUserService = mock(IfCustomerUserService.class);
		limiter = mock(LoginRateLimiter.class);
		service = new PasskeyServiceImple(passkeyDao, userDao, cache, customerUserService, limiter);
		RequestHeaderUtil.setUserId(USER);
		RequestHeaderUtil.setIp("1.2.3.4");
		when(limiter.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static PasskeyStartRequestDto start(String origin) {
		PasskeyStartRequestDto request = new PasskeyStartRequestDto();
		request.setOrigin(origin);
		return request;
	}

	private static PasskeyFinishRequestDto finish(String origin, String challenge) {
		PasskeyFinishRequestDto request = new PasskeyFinishRequestDto();
		request.setOrigin(origin);
		request.setChallengeId(challenge);
		request.setCredential("{}");
		return request;
	}

	@Test
	void loginStartKeepsTheChallengeAndReturnsOptions() {
		PasskeyStartDto out = service.loginStart(start(ORIGIN));
		assertTrue(out.getOptions().contains("challenge"));
		ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
		verify(cache).put(key.capture(), anyString(), any(Duration.class));
		assertTrue(key.getValue().endsWith(out.getChallengeId()));
	}

	@Test
	void anOriginOutsideTheListIsRefused() {
		KarthiException e = assertThrows(KarthiException.class, () -> service.loginStart(start("https://evil.example")));
		assertEquals(BaseError.PASSKEY_FAILED, e.getMessage());
		assertThrows(KarthiException.class, () -> service.loginStart(start(null)));
	}

	@Test
	void loginStartIsRateLimitedPerIp() {
		when(limiter.attempt(anyString(), anyLong(), anyLong())).thenReturn(false);
		KarthiException e = assertThrows(KarthiException.class, () -> service.loginStart(start(ORIGIN)));
		assertEquals(BaseError.TOO_MANY_LOGIN_ATTEMPTS, e.getMessage());
	}

	@Test
	void anUnknownOrUsedChallengeSignsNobodyIn() {
		when(cache.get(anyString())).thenReturn(null);
		assertThrows(KarthiException.class, () -> service.loginFinish(finish(ORIGIN, CHALLENGE)));
		assertThrows(KarthiException.class, () -> service.loginFinish(finish(ORIGIN, "not-a-uuid")));
		verify(customerUserService, never()).signInVerified(any());
	}

	@Test
	void aGarbledAnswerIsPasskeyFailedAndSignsNobodyIn() {
		PasskeyStartDto out = service.loginStart(start(ORIGIN));
		ArgumentCaptor<String> value = ArgumentCaptor.forClass(String.class);
		verify(cache).put(anyString(), value.capture(), any(Duration.class));
		when(cache.get(anyString())).thenReturn(value.getValue());
		when(cache.remove(anyString())).thenReturn(true);
		KarthiException e = assertThrows(KarthiException.class, () -> service.loginFinish(finish(ORIGIN, out.getChallengeId())));
		assertEquals(BaseError.PASSKEY_FAILED, e.getMessage());
		verify(customerUserService, never()).signInVerified(any());
	}

	@Test
	void registerStartNeedsAnActiveUserAndRespectsTheLimit() {
		when(userDao.findById(any())).thenReturn(null);
		assertThrows(KarthiException.class, () -> service.registerStart(start(ORIGIN)));
		WealthUserEntity user = new WealthUserEntity();
		user.setEmail("a@b.co");
		when(userDao.findById(any())).thenReturn(user);
		WealthPasskeyEntity row = new WealthPasskeyEntity();
		row.setUserHandle("AAAA");
		when(passkeyDao.findByUser(USER)).thenReturn(java.util.Collections.nCopies(10, row));
		assertThrows(KarthiException.class, () -> service.registerStart(start(ORIGIN)));
	}

	@Test
	void registerStartGivesOptionsAndBindsTheChallengeToTheCaller() {
		WealthUserEntity user = new WealthUserEntity();
		user.setEmail("a@b.co");
		when(userDao.findById(any())).thenReturn(user);
		when(passkeyDao.findByUser(USER)).thenReturn(List.of());
		PasskeyStartDto out = service.registerStart(start(ORIGIN));
		assertTrue(out.getOptions().contains("a@b.co"));
		ArgumentCaptor<String> value = ArgumentCaptor.forClass(String.class);
		verify(cache).put(anyString(), value.capture(), any(Duration.class));
		assertTrue(value.getValue().startsWith(USER + "\n"));
	}

	@Test
	void aChallengeRaisedByAnotherUserIsRefused() {
		when(cache.get(anyString())).thenReturn("99999999-9999-9999-9999-999999999999\n{}");
		when(cache.remove(anyString())).thenReturn(true);
		assertThrows(KarthiException.class, () -> service.registerFinish(finish(ORIGIN, CHALLENGE)));
		verify(passkeyDao, never()).insert(any());
	}

	@Test
	void removeOnlyTouchesTheCallersOwnPasskey() {
		String id = "33333333-3333-3333-3333-333333333333";
		IdRequestDto request = new IdRequestDto();
		request.setId(id);
		when(passkeyDao.deleteOwn(eq(id), eq(USER))).thenReturn(false);
		KarthiException e = assertThrows(KarthiException.class, () -> service.remove(request));
		assertEquals(BaseError.PASSKEY_NOT_FOUND, e.getMessage());
		when(passkeyDao.deleteOwn(eq(id), eq(USER))).thenReturn(true);
		when(passkeyDao.findByUser(USER)).thenReturn(List.of());
		PasskeyListDto left = service.remove(request);
		assertFalse(left == null);
		request.setId("x");
		assertThrows(KarthiException.class, () -> service.remove(request));
	}
}

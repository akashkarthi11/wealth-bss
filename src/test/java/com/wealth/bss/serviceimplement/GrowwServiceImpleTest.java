package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.GrowwClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.UpstoxClient;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.GrowwSaveRequestDto;
import com.wealth.common.model.dto.admin.GrowwStatusDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class GrowwServiceImpleTest {

	private static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String SECRET = "JBSWY3DPEHPK3PXP";
	private static final String BASE = "https://api.groww.in";

	private IfWealthConnectionDao connections;
	private IfWealthUserConnectionDao users;
	private IfWealthInvestmentDao investments;
	private GrowwClient client;
	private SettingsCipher cipher;
	private GrowwServiceImple service;
	private final Map<String, WealthUserConnectionEntity> store = new HashMap<>();
	private WealthConnectionEntity provider;

	@org.junit.jupiter.api.AfterEach
	void clearTheSignedInUser() {
		com.wealth.common.utils.generic.RequestHeaderUtil.clear();
	}

	@BeforeEach
	void setUp() {
		connections = mock(IfWealthConnectionDao.class);
		users = mock(IfWealthUserConnectionDao.class);
		investments = mock(IfWealthInvestmentDao.class);
		client = mock(GrowwClient.class);
		cipher = new SettingsCipher(KEY);
		provider = new WealthConnectionEntity();
		provider.setProvider("groww");
		provider.setBaseUrl(BASE);
		provider.setEnabled(true);
		when(connections.findAll()).thenAnswer(i -> List.of(provider));
		IfWealthAccountDao accounts = mock(IfWealthAccountDao.class);
		accountsHolder = accounts;
		nexusHolder = mock(IfNexusReadService.class);
		WealthAccountEntity demat = new WealthAccountEntity();
		demat.setId("acc-1");
		demat.setAccountKey("groww-demat");
		when(accounts.findByUser(any())).thenReturn(List.of(demat));
		when(investments.saveBrokerHoldings(any(), any(), any(), any())).thenReturn(new int[] { 1, 0 });
		store.clear();
		when(users.find(any(), any())).thenAnswer(i -> store.get(i.getArgument(0) + "|" + i.getArgument(1)));
		when(users.upsert(any())).thenAnswer(i -> {
			WealthUserConnectionEntity e = i.getArgument(0);
			WealthUserConnectionEntity old = store.get(e.getUserId() + "|" + e.getProvider());
			if (old != null) {
				e.setLastStatus(old.getLastStatus());
				e.setLastCheckedAt(old.getLastCheckedAt());
			}
			store.put(e.getUserId() + "|" + e.getProvider(), e);
			return e;
		});
		when(users.saveCheck(any(), any(), any())).thenAnswer(i -> {
			WealthUserConnectionEntity e = store.get(i.getArgument(0) + "|" + i.getArgument(1));
			if (e != null) {
				e.setLastStatus(i.getArgument(2));
				e.setLastCheckedAt(new Timestamp(1_000L));
			}
			return e;
		});
		when(users.findByProvider("groww")).thenAnswer(i -> List.copyOf(store.values()));
		when(users.delete(any(), any())).thenAnswer(i -> store.remove(i.getArgument(0) + "|" + i.getArgument(1)) != null);
		RequestHeaderUtil.setUserId(USER);
		clockAt("2026-12-30T10:00:00");
		doReturn(List.of(new GrowwClient.Holding("RELIANCE", "INE545U01014", BigDecimal.TEN, new BigDecimal("100"), BigDecimal.ONE))).when(client).holdings(any(), any());
		doReturn("made-token").when(client).generateToken(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
	}

	private IfNexusReadService nexusHolder;
	private IfWealthAccountDao accountsHolder;

	private void clockAt(String istTime) {
		service = new GrowwServiceImple(connections, users, accountsHolder == null ? mock(IfWealthAccountDao.class) : accountsHolder, investments, cipher, client,
				nexusHolder == null ? mock(IfNexusReadService.class) : nexusHolder,
				Clock.fixed(ZonedDateTime.parse(istTime + "+05:30[Asia/Kolkata]").toInstant(), ZoneId.of("Asia/Kolkata")));
	}

	private GrowwSaveRequestDto token(String value) {
		GrowwSaveRequestDto request = new GrowwSaveRequestDto();
		request.setToken(value);
		return request;
	}

	private GrowwSaveRequestDto auto() {
		GrowwSaveRequestDto request = new GrowwSaveRequestDto();
		request.setApiKey("the-api-key");
		request.setTotpSecret("jbsw y3dp-ehpk 3pxp");
		return request;
	}

	private String codeOf(Runnable call) {
		return assertThrows(KarthiException.class, call::run).getMessage();
	}

	@Test
	void aPastedTokenIsSavedEncryptedAndNeverReturnedAndATestFetchesTheHoldings() {
		clockAt("2026-12-30T10:00:00");
		GrowwStatusDto saved = service.save(token("  Bearer abc.def-123456  "));
		assertTrue(saved.isTokenSet());
		assertFalse(saved.isAutoSignIn());
		String stored = store.get(USER + "|groww").getCredentialEnc();
		assertFalse(stored.contains("abc.def"), "stored encrypted");
		assertTrue(cipher.decrypt(stored).contains("\"token\":\"abc.def-123456\""));
		GrowwStatusDto worked = service.test();
		assertEquals("ok", worked.getStatus());
		assertEquals("1 holding, 0 closed", worked.getFetchNote());
		verify(client).holdings(BASE, "abc.def-123456");
		verify(investments).saveBrokerHoldings(org.mockito.ArgumentMatchers.eq("owner"), org.mockito.ArgumentMatchers.eq("acc-1"), org.mockito.ArgumentMatchers.eq("groww"), any());
	}

	@Test
	void badInputIsRefusedAndNothingIsSaved() {
		for (String bad : new String[] { null, "", "   ", "two words", "has\ttab", "x".repeat(2001) }) {
			assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.save(token(bad))));
		}
		GrowwSaveRequestDto wrongSecret = new GrowwSaveRequestDto();
		wrongSecret.setApiKey("k");
		wrongSecret.setTotpSecret("not base32 !!");
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.save(wrongSecret)));
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.save(null)));
		assertTrue(store.isEmpty());
		when(connections.findAll()).thenReturn(List.of());
		assertEquals(BaseError.PROVIDER_NOT_FOUND, codeOf(() -> service.save(token("abc"))));
	}

	@Test
	void savingTheApiKeyAndSecretSignsInAtOnceAndKeepsThemEncrypted() {
		GrowwStatusDto saved = service.save(auto());
		assertTrue(saved.isAutoSignIn() && saved.isTokenSet());
		assertEquals("ok", saved.getStatus());
		verify(client).generateToken(org.mockito.ArgumentMatchers.eq(BASE), org.mockito.ArgumentMatchers.eq("the-api-key"), org.mockito.ArgumentMatchers.eq(SECRET), org.mockito.ArgumentMatchers.anyLong());
		String stored = store.get(USER + "|groww").getCredentialEnc();
		assertFalse(stored.contains("the-api-key") || stored.contains(SECRET) || stored.contains("made-token"));
	}

	@Test
	void aRefusedSignInStopsTheTriesUntilTheDetailsAreSavedAgainAndATestTriesOnce() {
		doThrow(new ExternalApiException(ExternalApiException.Code.AUTH_REFUSED, 401, "Groww refused the token call (HTTP 401)")).when(client).generateToken(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
		assertEquals("failed", service.save(auto()).getStatus());
		assertTrue(service.dueTasks(15).isEmpty(), "no tries after a refusal");
		doReturn("made-token").when(client).generateToken(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
		assertEquals("ok", service.test().getStatus(), "a pressed test tries again");
	}

	@Test
	void aRefusedTokenIsDroppedAndAnUncertainAnswerChangesNothing() {
		service.save(token("tok-1234"));
		doThrow(new ExternalApiException(ExternalApiException.Code.AUTH_REFUSED, 401, "Groww refused the holdings call (HTTP 401)")).when(client).holdings(any(), any());
		assertEquals("failed", service.test().getStatus());
		assertFalse(service.status().isTokenSet(), "a refused token is dropped");
		service.save(token("tok-1234"));
		doThrow(new ExternalApiException(ExternalApiException.Code.SLOW_DOWN, 429, "Groww answered HTTP 429")).when(client).holdings(any(), any());
		assertEquals(BaseError.BROKER_FETCH_FAILED, codeOf(() -> service.test()));
		assertTrue(service.status().isTokenSet());
	}

	@Test
	void aDueTaskSignsInAfterTheLast6AmAndFetchesEveryIntervalAndNotWithin30MinutesOfATry() {
		service.save(auto());
		assertEquals(1, service.dueTasks(15).size(), "the first holdings fetch is due");
		assertTrue(service.dueTasks(15).get(0).getAsBoolean());
		assertTrue(service.dueTasks(15).isEmpty(), "fetched just now");
		clockAt("2026-12-31T09:20:00");
		List<BooleanSupplier> tasks = service.dueTasks(15);
		assertEquals(1, tasks.size());
		assertTrue(tasks.get(0).getAsBoolean(), "signed in again, then fetched");
		verify(client, org.mockito.Mockito.times(2)).generateToken(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
		assertTrue(service.dueTasks(15).isEmpty());
	}

	@Test
	void aTestNeedsTheProviderOnAndTheOwnersOwnDetailsOnly() {
		service.save(token("tok-1234"));
		provider.setEnabled(false);
		assertEquals(BaseError.PROVIDER_NOT_FOUND, codeOf(() -> service.test()));
		provider.setEnabled(true);
		RequestHeaderUtil.setUserId("22222222-2222-2222-2222-222222222222");
		assertFalse(service.status().isTokenSet(), "another user sees nothing of it");
		assertFalse(service.remove());
		RequestHeaderUtil.setUserId(USER);
		assertTrue(service.remove());
		assertNull(store.get(USER + "|groww"));
	}
}

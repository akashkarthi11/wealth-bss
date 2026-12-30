package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.IndstocksClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.IndstocksSaveRequestDto;
import com.wealth.common.model.dto.admin.IndstocksStatusDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class IndstocksServiceImpleTest {

	private static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String OTHER = "22222222-2222-2222-2222-222222222222";

	private IfWealthConnectionDao connections;
	private IfWealthUserConnectionDao users;
	private SettingsCipher cipher;
	private IndstocksClient client;
	private com.wealth.bss.common.model.dao.IfWealthAccountDao accounts;
	private com.wealth.bss.common.model.dao.IfWealthInvestmentDao investments;
	private com.wealth.bss.nexus.service.IfNexusReadService nexus;
	private IndstocksServiceImple service;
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
		client = mock(IndstocksClient.class);
		accounts = mock(com.wealth.bss.common.model.dao.IfWealthAccountDao.class);
		investments = mock(com.wealth.bss.common.model.dao.IfWealthInvestmentDao.class);
		nexus = mock(com.wealth.bss.nexus.service.IfNexusReadService.class);
		com.wealth.bss.common.model.entity.WealthAccountEntity demat = new com.wealth.bss.common.model.entity.WealthAccountEntity();
		demat.setId("acc-1");
		demat.setAccountKey("indstocks-demat");
		when(accounts.findByUser(any())).thenReturn(List.of(demat));
		when(investments.saveBrokerHoldings(any(), any(), any(), any())).thenReturn(new int[] { 1, 0 });
		cipher = new SettingsCipher(KEY);
		provider = new WealthConnectionEntity();
		provider.setProvider("indstocks");
		provider.setBaseUrl("https://api.indstocks.com");
		provider.setEnabled(true);
		when(connections.findAll()).thenAnswer(i -> List.of(provider));
		store.clear();
		when(users.find(any(), any())).thenAnswer(i -> store.get(i.getArgument(0) + "|" + i.getArgument(1)));
		when(users.upsert(any())).thenAnswer(i -> {
			WealthUserConnectionEntity e = i.getArgument(0);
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
		when(users.delete(any(), any())).thenAnswer(i -> store.remove(i.getArgument(0) + "|" + i.getArgument(1)) != null);
		RequestHeaderUtil.setUserId(USER);
		service = new IndstocksServiceImple(connections, users, accounts, investments, cipher, client, nexus);
	}

	private IndstocksSaveRequestDto token(String value) {
		IndstocksSaveRequestDto request = new IndstocksSaveRequestDto();
		request.setToken(value);
		return request;
	}

	private String codeOf(Runnable call) {
		return assertThrows(KarthiException.class, call::run).getMessage();
	}

	@Test
	void theTokenIsSavedEncryptedPerUserAndNeverReturned() {
		IndstocksStatusDto before = service.status();
		assertTrue(before.isProviderOn());
		assertFalse(before.isTokenSet());

		IndstocksStatusDto saved = service.save(token("  Bearer abc.def-123456  "));
		assertTrue(saved.isTokenSet());
		WealthUserConnectionEntity row = store.get(USER + "|indstocks");
		assertTrue(cipher.decrypt(row.getCredentialEnc()).contains("\"token\":\"abc.def-123456\""), "trimmed and without a pasted Bearer prefix");
		assertFalse(row.getCredentialEnc().contains("abc.def"), "stored encrypted");
		assertEquals("3456", row.getKeyHint());

		RequestHeaderUtil.setUserId(OTHER);
		assertFalse(service.status().isTokenSet(), "another user sees nothing of it");
	}

	@Test
	void aBadTokenOrAMissingProviderRowIsRefusedAndNothingIsSaved() {
		for (String bad : new String[] { null, "", "   ", "two words", "has\ttab", "x".repeat(501) }) {
			assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.save(token(bad))));
		}
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.save(null)));
		assertTrue(store.isEmpty());
		when(connections.findAll()).thenReturn(List.of());
		assertEquals(BaseError.PROVIDER_NOT_FOUND, codeOf(() -> service.save(token("abc"))));
	}


	@Test
	void todaysExecutedOrdersAreSavedAsTradesByIsinAndAFailedOrderBookNeverFailsTheFetch() {
		service.save(token("tok-1234"));
		org.mockito.Mockito.doReturn(List.of(new IndstocksClient.Holding("CUPID", "INE509F01029", java.math.BigDecimal.ONE, new java.math.BigDecimal("217.3"), java.math.BigDecimal.ONE)))
				.when(client).holdings(any(), any());
		org.mockito.Mockito.doReturn(List.of(new IndstocksClient.Trade("EQ-1", "INE509F01029", "Cupid Limited", "BUY", new java.math.BigDecimal("3"), new java.math.BigDecimal("217.3"),
				java.time.LocalDate.parse("2026-12-19")))).when(client).trades(any(), any());

		assertEquals("ok", service.test().getStatus());

		@SuppressWarnings("unchecked")
		org.mockito.ArgumentCaptor<List<com.wealth.bss.common.model.entity.WealthBrokerTradeEntity>> saved = org.mockito.ArgumentCaptor.forClass(List.class);
		verify(investments).saveBrokerTrades(org.mockito.ArgumentMatchers.eq("owner"), org.mockito.ArgumentMatchers.eq(USER), org.mockito.ArgumentMatchers.eq("indstocks"), saved.capture());
		var row = saved.getValue().get(0);
		assertEquals("INE509F01029", row.getIsin());
		assertEquals("CUPID LIMITED", row.getSymbol());
		assertEquals("buy", row.getSide());
		assertEquals("EQ-1", row.getTradeId());

		org.mockito.Mockito.doThrow(new com.wealth.bss.config.ExternalApiException(com.wealth.bss.config.ExternalApiException.Code.REMOTE_ERROR, "INDstocks answered HTTP 500")).when(client).trades(any(), any());
		service = new IndstocksServiceImple(connections, users, accounts, investments, cipher, client, nexus);
		assertEquals("ok", service.test().getStatus(), "the holdings fetch still works");
	}
	@Test
	void aTestMarksTheTokenWorkingOrRefusedAndAnUncertainAnswerChangesNothing() {
		assertEquals(BaseError.CREDENTIALS_INCOMPLETE, codeOf(() -> service.test()));
		service.save(token("tok-1234"));

		org.mockito.Mockito.doReturn(List.of(new IndstocksClient.Holding("CUPID", "INE509F01029", java.math.BigDecimal.ONE, new java.math.BigDecimal("217.3"), java.math.BigDecimal.ONE)))
				.when(client).holdings("https://api.indstocks.com", "tok-1234");
		IndstocksStatusDto worked = service.test();
		assertEquals("ok", worked.getStatus());
		assertEquals("1 holding, 0 closed", worked.getFetchNote());
		verify(investments).saveBrokerHoldings(org.mockito.ArgumentMatchers.eq("owner"), org.mockito.ArgumentMatchers.eq("acc-1"), org.mockito.ArgumentMatchers.eq("indstocks"), any());
		org.mockito.Mockito.doThrow(new com.wealth.bss.config.ExternalApiException(com.wealth.bss.config.ExternalApiException.Code.AUTH_REFUSED, "INDstocks refused the token (HTTP 401)")).when(client).holdings(any(), any());
		assertEquals("failed", service.test().getStatus());
		assertFalse(service.status().isTokenSet(), "a refused token is dropped");
		service.save(token("tok-1234"));

		org.mockito.Mockito.doThrow(new com.wealth.bss.config.ExternalApiException(com.wealth.bss.config.ExternalApiException.Code.REMOTE_ERROR, "INDstocks answered HTTP 429")).when(client).holdings(any(), any());
		assertEquals(BaseError.BROKER_FETCH_FAILED, codeOf(() -> service.test()));
		org.mockito.Mockito.doThrow(new IllegalStateException("INDstocks could not be reached")).when(client).holdings(any(), any());
		assertEquals(BaseError.BROKER_FETCH_FAILED, codeOf(() -> service.test()));
		assertTrue(service.status().isTokenSet(), "a 429 or a network failure says nothing about the token");
	}

	@Test
	void aTestNeedsTheProviderSwitchedOnAndNoCallIsMadeWithoutIt() {
		service.save(token("tok-1234"));
		provider.setEnabled(false);
		assertEquals(BaseError.PROVIDER_NOT_FOUND, codeOf(() -> service.test()));
		verify(client, never()).holdings(any(), any());
		assertFalse(service.status().isProviderOn());
	}

	@Test
	void removingTheTokenDeletesOnlyTheCallersOwn() {
		service.save(token("tok-1234"));
		RequestHeaderUtil.setUserId(OTHER);
		assertFalse(service.remove(), "the other user has none");
		RequestHeaderUtil.setUserId(USER);
		assertTrue(service.remove());
		assertNull(store.get(USER + "|indstocks"));
		assertFalse(service.status().isTokenSet());
	}

	private static final String SECRET = "JBSWY3DPEHPK3PXP";

	private IndstocksSaveRequestDto auto() {
		IndstocksSaveRequestDto request = new IndstocksSaveRequestDto();
		request.setClientId("client-1234");
		request.setMpin("123456");
		request.setTotpSecret("jbsw y3dp-ehpk 3pxp");
		return request;
	}

	private void clockAt(String istTime) {
		service = new IndstocksServiceImple(connections, users, accounts, investments, cipher, client, nexus, java.time.Clock.fixed(java.time.ZonedDateTime.parse(istTime + "+05:30[Asia/Kolkata]").toInstant(), java.time.ZoneId.of("Asia/Kolkata")));
	}

	@Test
	void savingTheThreeDetailsSignsInAtOnceAndKeepsThemEncrypted() {
		clockAt("2026-12-10T10:00:00");
		when(client.generateToken(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyLong())).thenReturn("made-token");
		IndstocksStatusDto saved = service.save(auto());
		assertTrue(saved.isAutoSignIn());
		assertTrue(saved.isTokenSet());
		assertEquals("ok", saved.getStatus());
		verify(client).generateToken(any(), org.mockito.ArgumentMatchers.eq("client-1234"), org.mockito.ArgumentMatchers.eq("123456"), org.mockito.ArgumentMatchers.eq(SECRET), org.mockito.ArgumentMatchers.anyLong());
		String stored = store.get(USER + "|indstocks").getCredentialEnc();
		assertFalse(stored.contains("123456") || stored.contains(SECRET) || stored.contains("made-token"));
	}

	@Test
	void aRefusedSignInStopsTheTriesUntilTheDetailsAreSavedAgain() {
		clockAt("2026-12-10T10:00:00");
		when(client.generateToken(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyLong())).thenThrow(new com.wealth.bss.config.ExternalApiException(com.wealth.bss.config.ExternalApiException.Code.AUTH_REFUSED, "INDstocks refused the sign-in (HTTP 401)"));
		assertEquals("failed", service.save(auto()).getStatus());
		when(users.findByProvider("indstocks")).thenReturn(List.of(store.get(USER + "|indstocks")));
		assertTrue(service.dueTasks(15).isEmpty(), "no tries after a refusal");
		org.mockito.Mockito.doReturn("made-token").when(client).generateToken(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
		service.save(newClientId());
		assertEquals("ok", service.status().getStatus());
	}

	@Test
	void aDueTaskSignsInOnlyWhenTheTokenIsFromBeforeTheLast7AmAndNotWithin30MinutesOfATry() {
		clockAt("2026-12-10T10:00:00");
		when(client.generateToken(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyLong())).thenReturn("made-token");
		service.save(auto());
		when(users.findByProvider("indstocks")).thenAnswer(i -> List.of(store.get(USER + "|indstocks")));
		assertEquals(1, service.dueTasks(15).size(), "a token made today is still good; only the first holdings fetch is due");
		assertTrue(service.dueTasks(15).get(0).getAsBoolean());
		assertTrue(service.dueTasks(15).isEmpty(), "fetched just now");
		clockAt("2026-12-11T09:20:00");
		List<java.util.function.BooleanSupplier> tasks = service.dueTasks(15);
		assertEquals(1, tasks.size());
		assertTrue(tasks.get(0).getAsBoolean());
		assertTrue(service.dueTasks(15).isEmpty(), "signed in again");
	}

	private IndstocksSaveRequestDto newClientId() {
		IndstocksSaveRequestDto request = auto();
		request.setClientId("client-5678");
		return request;
	}

	@Test
	void aSavedTokenFromBeforeStillWorksAsTheBareToken() {
		WealthUserConnectionEntity old = new WealthUserConnectionEntity();
		old.setUserId(USER);
		old.setProvider("indstocks");
		old.setCredentialEnc(cipher.encrypt("plain-token-1"));
		store.put(USER + "|indstocks", old);
		when(client.holdings("https://api.indstocks.com", "plain-token-1")).thenReturn(List.of());
		assertTrue(service.status().isTokenSet());
		assertFalse(service.status().isAutoSignIn());
		assertEquals("ok", service.test().getStatus());
	}

	@Test
	void usStocksAreKeptInTheirOwnUsdAccountAndNeverFailTheFetch() {
		service.save(token("tok-1234"));
		com.wealth.bss.common.model.entity.WealthAccountEntity created = new com.wealth.bss.common.model.entity.WealthAccountEntity();
		created.setId("acc-us");
		when(accounts.insert(any())).thenReturn(created);
		org.mockito.Mockito.doReturn(List.of(new IndstocksClient.Holding("CUPID", "INE509F01029", java.math.BigDecimal.ONE, new java.math.BigDecimal("217.3"), java.math.BigDecimal.ONE)))
				.when(client).holdings(any(), any());
		org.mockito.Mockito.doReturn(List.of(new IndstocksClient.Holding("vti", "", new java.math.BigDecimal("0.0265"), new java.math.BigDecimal("374.89"), java.math.BigDecimal.ZERO)))
				.when(client).usHoldings(any(), any());
		assertEquals("1 holding, 0 closed; 1 US stock, 0 closed", service.test().getFetchNote());
		verify(investments).saveBrokerHoldings(org.mockito.ArgumentMatchers.eq("owner"), org.mockito.ArgumentMatchers.eq("acc-1"), org.mockito.ArgumentMatchers.eq("indstocks"), any());
		org.mockito.ArgumentCaptor<List<com.wealth.bss.common.model.entity.WealthHoldingEntity>> us = org.mockito.ArgumentCaptor.forClass(List.class);
		verify(investments).saveBrokerHoldings(org.mockito.ArgumentMatchers.eq("owner"), org.mockito.ArgumentMatchers.eq("acc-us"), org.mockito.ArgumentMatchers.eq("indstocks"), us.capture());
		assertEquals("us_equity", us.getValue().get(0).getInstrument().getAssetClass());
		assertEquals("USD", us.getValue().get(0).getInstrument().getCurrency());
		assertEquals("VTI", us.getValue().get(0).getInstrument().getPriceSourceSymbol());

		org.mockito.Mockito.doThrow(new IllegalStateException("down")).when(client).usHoldings(any(), any());
		assertEquals("ok", service.test().getStatus());
		assertEquals("1 holding, 0 closed; US stocks not read", service.status().getFetchNote(), "US stocks failing never fails the fetch");
	}
}

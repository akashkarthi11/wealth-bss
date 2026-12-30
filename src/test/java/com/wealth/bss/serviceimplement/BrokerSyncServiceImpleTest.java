package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthPriceHistoryRowEntity;
import com.wealth.bss.config.AngelOneClient;
import com.wealth.bss.config.AngelOneClient.Holding;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfThirdPartyService;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.ProviderRequestDto;
import com.wealth.common.model.dto.admin.ThirdPartyDto;

class BrokerSyncServiceImpleTest {

	private static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
	private static final String OWNER = "11111111-1111-1111-1111-111111111111";

	private IfRequestContextService context;
	private IfWealthConnectionDao connections;
	private IfWealthAccountDao accounts;
	private IfWealthInvestmentDao investments;
	private SettingsCipher cipher;
	private AngelOneClient angel;
	private com.wealth.bss.config.YahooClient yahoo;
	private IfThirdPartyService thirdParty;
	private IfNexusCacheService nexusCache;
	private IfNexusReadService nexusRead;
	private com.wealth.bss.nexus.service.IfApiUsageService usage;
	private com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao balances;
	private BrokerSyncServiceImple service;
	private com.wealth.bss.serviceinterface.IfZerodhaService zerodha;
	private com.wealth.bss.serviceinterface.IfUpstoxService upstox;
	private com.wealth.bss.serviceinterface.IfIndstocksService indstocks;
	private com.wealth.bss.serviceinterface.IfGrowwService groww;
	private com.wealth.bss.serviceinterface.IfStockListService stockList;
	private com.wealth.bss.common.model.dao.IfWealthUserConnectionDao users;
	private final java.util.Map<String, com.wealth.bss.common.model.entity.WealthUserConnectionEntity> store = new java.util.HashMap<>();

	@org.junit.jupiter.api.AfterEach
	void clearTheSignedInUser() {
		com.wealth.common.utils.generic.RequestHeaderUtil.clear();
	}

	@BeforeEach
	void setUp() {
		context = mock(IfRequestContextService.class);
		connections = mock(IfWealthConnectionDao.class);
		accounts = mock(IfWealthAccountDao.class);
		investments = mock(IfWealthInvestmentDao.class);
		cipher = new SettingsCipher(KEY);
		angel = spy(new AngelOneClient());
		org.mockito.Mockito.doReturn(List.of()).when(angel).trades(any(), any());
		yahoo = mock(com.wealth.bss.config.YahooClient.class);
		thirdParty = mock(IfThirdPartyService.class);
		nexusCache = mock(IfNexusCacheService.class);
		nexusRead = mock(IfNexusReadService.class);
		ThirdPartyDto row = new ThirdPartyDto();
		row.setProvider("angel-one");
		when(thirdParty.list()).thenReturn(List.of(row));
		when(nexusCache.tryLock(any(), any(java.time.Duration.class))).thenReturn(true);
		when(connections.saveFetchResult(any())).thenAnswer(i -> i.getArgument(0));
		when(investments.saveBrokerHoldings(any(), any(), any(), anyList())).thenReturn(new int[] { 2, 1 });
		usage = mock(com.wealth.bss.nexus.service.IfApiUsageService.class);
		org.mockito.Mockito.doAnswer(i -> {
			((java.util.function.BooleanSupplier) i.getArgument(1)).getAsBoolean();
			return null;
		}).when(usage).runJob(any(), any());
		balances = mock(com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao.class);
		zerodha = mock(com.wealth.bss.serviceinterface.IfZerodhaService.class);
		when(zerodha.dueTasks(org.mockito.ArgumentMatchers.anyInt())).thenReturn(new java.util.ArrayList<>());
		upstox = mock(com.wealth.bss.serviceinterface.IfUpstoxService.class);
		indstocks = mock(com.wealth.bss.serviceinterface.IfIndstocksService.class);
		groww = mock(com.wealth.bss.serviceinterface.IfGrowwService.class);
		when(groww.dueTasks(org.mockito.ArgumentMatchers.anyInt())).thenReturn(new java.util.ArrayList<>());
		when(indstocks.dueTasks(org.mockito.ArgumentMatchers.anyInt())).thenReturn(new java.util.ArrayList<>());
		stockList = mock(com.wealth.bss.serviceinterface.IfStockListService.class);
		when(stockList.dueTasks()).thenReturn(new java.util.ArrayList<>());
		when(upstox.dueTasks(org.mockito.ArgumentMatchers.anyInt())).thenReturn(new java.util.ArrayList<>());
		users = mock(com.wealth.bss.common.model.dao.IfWealthUserConnectionDao.class);
		store.clear();
		when(users.find(any(), any())).thenAnswer(i -> store.get(i.getArgument(0) + "|" + i.getArgument(1)));
		when(users.upsert(any())).thenAnswer(i -> {
			com.wealth.bss.common.model.entity.WealthUserConnectionEntity e = i.getArgument(0);
			store.put(e.getUserId() + "|" + e.getProvider(), e);
			return e;
		});
		when(users.saveCredential(any(), any(), any())).thenAnswer(i -> {
			com.wealth.bss.common.model.entity.WealthUserConnectionEntity e = store.get(i.getArgument(0) + "|" + i.getArgument(1));
			if (e != null) {
				e.setCredentialEnc(i.getArgument(2));
			}
			return e;
		});
		when(users.findByProvider(any())).thenAnswer(i -> new java.util.ArrayList<>(store.values()));
		when(users.delete(any(), any())).thenAnswer(i -> store.remove(i.getArgument(0) + "|" + i.getArgument(1)) != null);
		com.wealth.common.utils.generic.RequestHeaderUtil.setUserId(OWNER);
		moving = new Moving(java.time.ZonedDateTime.parse("2026-12-01T10:00:00+05:30[Asia/Kolkata]").toInstant());
		jobs = new com.wealth.bss.config.JobSettings();
		service = new BrokerSyncServiceImple(context, connections, accounts, investments, cipher, angel, yahoo, thirdParty, nexusCache, usage, nexusRead, balances, users, zerodha, upstox, indstocks, groww, stockList, jobs, moving, 0L,
				new long[] { 0L, 0L, 0L }, Runnable::run, SERVICE_KEY);
	}

	private static final String SERVICE_KEY = "the-service-key";
	private com.wealth.bss.config.JobSettings jobs;
	private Moving moving;

	// A clock the test moves: starts Tuesday 1 Dec 2026, 10:00 IST (inside the fetch window).
	private static final class Moving extends java.time.Clock {
		private java.time.Instant now;

		Moving(java.time.Instant start) {
			this.now = start;
		}

		void set(String isoIst) {
			now = java.time.ZonedDateTime.parse(isoIst + "+05:30[Asia/Kolkata]").toInstant();
		}

		void plusMinutes(long minutes) {
			now = now.plusSeconds(minutes * 60);
		}

		@Override
		public java.time.ZoneId getZone() {
			return java.time.ZoneId.of("Asia/Kolkata");
		}

		@Override
		public java.time.Clock withZone(java.time.ZoneId zone) {
			return this;
		}

		@Override
		public java.time.Instant instant() {
			return now;
		}
	}

	private WealthConnectionEntity angelRow(boolean complete, boolean enabled, boolean autoFetch, String owner) {
		WealthConnectionEntity row = new WealthConnectionEntity();
		row.setProvider("angel-one");
		row.setBaseUrl("https://apiconnect.angelone.in");
		row.setCredentialEnc(cipher.encrypt("api-key"));
		row.setCredentialExtraEnc(cipher.encrypt(complete ? "{\"clientCode\":\"A1\",\"pin\":\"1234\",\"totpSecret\":\"JBSWY3DP\",\"macAddress\":\"00:11\"}" : "{\"clientCode\":\"A1\"}"));
		row.setEnabled(enabled);
		row.setAutoFetch(autoFetch);
		row.setOwnerUserId(owner);
		return row;
	}

	private ProviderRequestDto request(String provider) {
		ProviderRequestDto r = new ProviderRequestDto();
		r.setProvider(provider);
		return r;
	}

	private String codeOf(Runnable call) {
		return assertThrows(KarthiException.class, call::run).getMessage();
	}

	private WealthAccountEntity account(String id) {
		WealthAccountEntity a = new WealthAccountEntity();
		a.setId(id);
		a.setAccountKey("angel-one-demat");
		return a;
	}

	private Holding holding(String symbol, String exchange, String quantity, String average, String last) {
		return new Holding(symbol, "INE" + symbol, exchange, "1", new BigDecimal(quantity), new BigDecimal(average), new BigDecimal(last), "DELIVERY", new BigDecimal("2"), BigDecimal.ZERO,
				new BigDecimal("0.2"), new BigDecimal("2400"), new BigDecimal("-5"), new BigDecimal("-0.2"));
	}

	private com.wealth.common.model.dto.admin.BrokerUserSaveRequestDto login(String apiKey, String code, String pin, String totp, String mac, boolean auto) {
		com.wealth.common.model.dto.admin.BrokerUserSaveRequestDto r = new com.wealth.common.model.dto.admin.BrokerUserSaveRequestDto();
		r.setApiKey(apiKey);
		r.setClientCode(code);
		r.setPin(pin);
		r.setTotpSecret(totp);
		r.setMacAddress(mac);
		r.setAutoFetch(auto);
		return r;
	}

	@Test
	void aUserSavesTheirOwnLoginEncryptedAndTheStatusOnlyShowsWhichValuesAreSaved() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		var status = service.userSave(login("my-api-key", "A1", "", "", "", true));
		assertFalse(status.isSaved(), "the login is not complete yet");
		assertTrue(status.isApiKeySet() && status.isClientCodeSet() && !status.isPinSet() && !status.isTotpSet() && !status.isAutoFetch() && status.isProviderOn());

		status = service.userSave(login("", "", "1234", "JBSWY3DP", "00:11", true));
		assertTrue(status.isSaved() && status.isApiKeySet() && status.isMacSet(), "a blank value keeps the saved one");
		String stored = store.get(OWNER + "|angel-one").getCredentialEnc();
		assertFalse(stored.contains("my-api-key") || stored.contains("1234"), "the saved block is encrypted");
		assertTrue(cipher.decrypt(stored).contains("my-api-key"));
		assertEquals("-key", store.get(OWNER + "|angel-one").getKeyHint());

		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.userSave(login("x".repeat(201), "", "", "", "", false))));
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.userSave(login("a\nb", "", "", "", "", false))));
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.userSave(null)));
		when(connections.findAll()).thenReturn(List.of());
		assertEquals(BaseError.PROVIDER_NOT_FOUND, codeOf(() -> service.userSave(login("k", "", "", "", "", false))));
	}

	@Test
	void theSavedValuesAreShownOnlyToTheirOwner() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		service.userSave(login("my-api-key", "A1", "1234", "JBSWY3DP", "00:11", false));

		var shown = service.userValuesShown();

		assertEquals("my-api-key", shown.getApiKey());
		assertEquals("A1", shown.getClientCode());
		assertEquals("1234", shown.getPin());
		assertEquals("JBSWY3DP", shown.getTotpSecret());
		assertEquals("00:11", shown.getMacAddress());
		com.wealth.common.utils.generic.RequestHeaderUtil.setUserId("22222222-2222-2222-2222-222222222222");
		assertNull(service.userValuesShown().getPin(), "another user sees nothing of the owner's login");
		com.wealth.common.utils.generic.RequestHeaderUtil.setUserId(OWNER);
	}

	@Test
	void theSharedLoginIsMovedToItsOwnerOnFirstUseAndThenEmptied() {
		WealthConnectionEntity shared = angelRow(true, true, true, OWNER);
		shared.setLastFetchNote("2 holdings, 0 closed");
		when(connections.findAll()).thenReturn(List.of(shared));

		var status = service.userStatus();

		assertTrue(status.isSaved() && status.isAutoFetch() && status.isProviderOn());
		assertEquals("2 holdings, 0 closed", status.getFetchNote());
		verify(connections).clearCredential("angel-one");
		assertTrue(cipher.decrypt(store.get(OWNER + "|angel-one").getCredentialEnc()).contains("api-key"));

		com.wealth.common.utils.generic.RequestHeaderUtil.setUserId("22222222-2222-2222-2222-222222222222");
		assertFalse(service.userStatus().isSaved(), "another user does not get the owner's login");
		com.wealth.common.utils.generic.RequestHeaderUtil.setUserId(OWNER);
	}

	@Test
	void aFetchSavesTodaysSharesTradesOnceAndAFailedTradeBookNeverFailsTheFetch() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		service.userSave(login("k", "A1", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), null)).when(angel).portfolio(any(), any());
		org.mockito.Mockito.doReturn(List.of(new AngelOneClient.Trade("NSE", "LT-EQ", "BUY", new java.math.BigDecimal("3"), new java.math.BigDecimal("3500.5"), "O1", "F1"))).when(angel).trades(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("demat-1")));

		service.userFetch();
		service.userFetch();

		var saved = org.mockito.ArgumentCaptor.forClass(List.class);
		verify(investments, org.mockito.Mockito.times(1)).saveBrokerTrades(eq("owner"), eq(OWNER), eq("angel-one"), saved.capture());
		var row = (com.wealth.bss.common.model.entity.WealthBrokerTradeEntity) saved.getValue().get(0);
		assertEquals("LT", row.getSymbol());
		assertEquals("buy", row.getSide());
		assertEquals("O1:F1", row.getTradeId());
	}

	@Test
	void aTradeBookFailureDoesNotFailTheFetch() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		service.userSave(login("k", "A1", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), null)).when(angel).portfolio(any(), any());
		org.mockito.Mockito.doThrow(new IllegalStateException("Angel One refused the request")).when(angel).trades(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("demat-1")));

		assertEquals("2 holdings, 1 closed; cash not read", service.userFetch().getFetchNote());
		verify(investments, never()).saveBrokerTrades(any(), any(), any(), anyList());
	}

	@Test
	void aUserFetchWritesTheirOwnHoldingsKeepsTheNoteAndRefusesAnIncompleteLogin() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		service.userSave(login("k", "A1", "", "", "", false));
		assertEquals(BaseError.CREDENTIALS_INCOMPLETE, codeOf(() -> service.userFetch()));
		verify(angel, never()).portfolio(any(), any());

		service.userSave(login("", "", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), null)).when(angel).portfolio(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("demat-1")));

		var status = service.userFetch();

		assertEquals("2 holdings, 1 closed; cash not read", status.getFetchNote());
		assertTrue(status.getFetchAt() != null);
		verify(investments).saveBrokerHoldings(eq("owner"), eq("demat-1"), any(), anyList());
		verify(nexusRead, org.mockito.Mockito.atLeastOnce()).evict(any(), eq(OWNER));

		org.mockito.Mockito.doThrow(new IllegalStateException("Angel One could not be reached")).when(angel).portfolio(any(), any());
		assertEquals(BaseError.BROKER_FETCH_FAILED, codeOf(() -> service.userFetch()));
		assertTrue(service.userStatus().getFetchNote().startsWith("Failed"));
		assertTrue(service.userRemove());
		assertFalse(service.userRemove());
	}

	@Test
	void theTickFetchesEveryUserWithACompleteLoginAndNotesTheFailureOnThatUserOnly() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		com.wealth.common.utils.generic.RequestHeaderUtil.setUserId("22222222-2222-2222-2222-222222222222");
		service.userSave(login("k2", "B2", "1234", "JBSWY3DP", "00:11", true));
		com.wealth.common.utils.generic.RequestHeaderUtil.setUserId(OWNER);
		service.userSave(login("k1", "A1", "", "", "", false));
		com.wealth.common.utils.generic.RequestHeaderUtil.setUserId("33333333-3333-3333-3333-333333333333");
		service.userSave(login("k3", "C3", "1234", "JBSWY3DP", "00:11", true));
		com.wealth.common.utils.generic.RequestHeaderUtil.setUserId(OWNER);
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), null)).doThrow(new IllegalStateException("Angel One could not be reached"))
				.when(angel).portfolio(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("demat-1")));

		assertEquals(2, service.syncDue(SERVICE_KEY));

		verify(angel, org.mockito.Mockito.times(2)).portfolio(any(), any());
		String noteOne = cipher.decrypt(store.get("22222222-2222-2222-2222-222222222222|angel-one").getCredentialEnc());
		String noteTwo = cipher.decrypt(store.get("33333333-3333-3333-3333-333333333333|angel-one").getCredentialEnc());
		assertTrue((noteOne.contains("holdings") && noteTwo.contains("Failed")) || (noteOne.contains("Failed") && noteTwo.contains("holdings")), "one user's failure does not stop the next");
		assertFalse(cipher.decrypt(store.get(OWNER + "|angel-one").getCredentialEnc()).contains("fetchNote"), "a user whose login is incomplete is not fetched");
	}

	@Test
	void fetchingIsForAnAdminAndOnlyForAngelOne() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.fetchNow(request("angel-one"))));
		org.mockito.Mockito.reset(context);
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.fetchNow(request("gemini"))));
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(() -> service.fetchNow(null)));
		when(connections.findAll()).thenReturn(List.of());
		assertEquals(BaseError.PROVIDER_NOT_FOUND, codeOf(() -> service.fetchNow(request("angel-one"))));
		verify(investments, never()).saveBrokerHoldings(any(), any(), any(), anyList());
	}

	@Test
	void anIncompleteLoginIsRefusedBeforeAnyCallToTheBroker() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, OWNER)));
		assertEquals(BaseError.CREDENTIALS_INCOMPLETE, codeOf(() -> service.fetchNow(request("angel-one"))));
		verify(angel, never()).portfolio(any(), any());
		verify(investments, never()).saveBrokerHoldings(any(), any(), any(), anyList());
	}

	@Test
	void theHoldingsAreWrittenToTheOwnersNewDematAccountWithSymbolsAndValuesMapped() {
		when(connections.findAll()).thenReturn(List.of(angelRow(true, true, false, OWNER)));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("RELIANCE-EQ", "NSE", "10", "2450.55", "2512.3"), holding("tcs-eq", "BSE", "3", "3500", "0"),
				holding("SOLD-EQ", "NSE", "0", "100", "100")), null)).when(angel).portfolio(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of());
		when(accounts.insert(any())).thenReturn(account("acc-1"));

		service.fetchNow(request("angel-one"));

		ArgumentCaptor<WealthAccountEntity> created = ArgumentCaptor.forClass(WealthAccountEntity.class);
		verify(accounts).insert(created.capture());
		assertEquals(OWNER, created.getValue().getUserId());
		assertEquals("demat_equity", created.getValue().getSubtypeCode());
		assertEquals("Angel One", created.getValue().getBankName());
		assertEquals("INR", created.getValue().getCurrency());

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthHoldingEntity>> saved = ArgumentCaptor.forClass(List.class);
		verify(investments).saveBrokerHoldings(eq("owner"), eq("acc-1"), eq("angel-one"), saved.capture());
		List<WealthHoldingEntity> rows = saved.getValue();
		assertEquals(2, rows.size(), "a share with quantity 0 is not a holding");
		assertEquals("RELIANCE", rows.get(0).getInstrument().getSymbol());
		assertEquals("RELIANCE.NS", rows.get(0).getInstrument().getPriceSourceSymbol());
		assertEquals("indian_equity", rows.get(0).getInstrument().getAssetClass());
		assertEquals("share", rows.get(0).getInstrument().getUnit());
		assertEquals(0, new BigDecimal("24505.50").compareTo(rows.get(0).getInvestedValue()));
		assertEquals(0, new BigDecimal("2512.3").compareTo(rows.get(0).getLastPrice()));
		assertEquals("INERELIANCE-EQ", rows.get(0).getInstrument().getIsin());
		assertEquals("NSE", rows.get(0).getInstrument().getExchange());
		assertEquals("DELIVERY", rows.get(0).getProduct());
		assertEquals(0, new BigDecimal("2").compareTo(rows.get(0).getT1Quantity()));
		assertEquals(0, new BigDecimal("2400").compareTo(rows.get(0).getBrokerClose()));
		assertEquals(0, new BigDecimal("-5").compareTo(rows.get(0).getBrokerPnl()));
		assertEquals(0, new BigDecimal("-0.2").compareTo(rows.get(0).getBrokerPnlPercent()));
		assertEquals("TCS", rows.get(1).getInstrument().getSymbol());
		assertEquals("TCS.BO", rows.get(1).getInstrument().getPriceSourceSymbol());

		verify(nexusRead).evict("investments", OWNER);
		verify(nexusRead).evict("accounts-overview", OWNER);
		ArgumentCaptor<WealthConnectionEntity> note = ArgumentCaptor.forClass(WealthConnectionEntity.class);
		verify(connections).saveFetchResult(note.capture());
		assertEquals("2 holdings, 1 closed; cash not read", note.getValue().getLastFetchNote());
		assertEquals("owner", note.getValue().getActor());
	}

	@Test
	void anExistingDematAccountIsReusedAndWithoutOwnerTheCallerIsUsed() {
		when(connections.findAll()).thenReturn(List.of(angelRow(true, true, false, null)));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), null)).when(angel).portfolio(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("acc-9")));
		try (var header = org.mockito.Mockito.mockStatic(com.wealth.common.utils.generic.RequestHeaderUtil.class)) {
			header.when(com.wealth.common.utils.generic.RequestHeaderUtil::getUserId).thenReturn(OWNER);
			service.fetchNow(request("angel-one"));
		}
		verify(accounts, never()).insert(any());
		verify(investments).saveBrokerHoldings(eq("owner"), eq("acc-9"), any(), anyList());
	}

	@Test
	void whenTheBrokerRefusesTheFailureIsNotedWithItsShortReasonAndNothingIsWritten() {
		when(connections.findAll()).thenReturn(List.of(angelRow(true, true, false, OWNER)));
		org.mockito.Mockito.doThrow(new IllegalStateException("Invalid totp")).when(angel).portfolio(any(), any());

		assertEquals(BaseError.BROKER_FETCH_FAILED, codeOf(() -> service.fetchNow(request("angel-one"))));

		ArgumentCaptor<WealthConnectionEntity> note = ArgumentCaptor.forClass(WealthConnectionEntity.class);
		verify(connections).saveFetchResult(note.capture());
		assertEquals("Failed: Invalid totp", note.getValue().getLastFetchNote());
		verify(investments, never()).saveBrokerHoldings(any(), any(), any(), anyList());
		verify(accounts, never()).insert(any());
	}

	@Test
	void theTickFetchesOnlyEnabledRowsWithTheSwitchOnAndAnOwnerAsCron() {
		when(connections.findAll()).thenReturn(List.of(angelRow(true, true, true, OWNER), angelRow(true, false, true, OWNER), angelRow(true, true, false, OWNER),
				angelRow(true, true, true, null)));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), null)).when(angel).portfolio(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("acc-1")));

		service.syncDue(SERVICE_KEY);

		verify(investments, org.mockito.Mockito.times(1)).saveBrokerHoldings(eq("cron"), eq("acc-1"), any(), anyList());
		verify(connections).clearCredential("angel-one");
		assertTrue(cipher.decrypt(store.get(OWNER + "|angel-one").getCredentialEnc()).contains("fetchNote"), "the owner's login was moved to their own connection and the note kept there");
		verify(connections, never()).saveFetchResult(any());
	}

	@Test
	void theTickSkipsWhenTheNexusLockIsHeldAndGoesAheadWhenItIsFree() {
		when(connections.findAll()).thenReturn(List.of(angelRow(true, true, true, OWNER)));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(), null)).when(angel).portfolio(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("acc-1")));

		when(nexusCache.tryLock(eq("wealth:broker-fetch:lock"), any(java.time.Duration.class))).thenReturn(false);
		assertEquals(0, service.syncDue(SERVICE_KEY));
		verify(angel, never()).portfolio(any(), any());

		when(nexusCache.tryLock(eq("wealth:broker-fetch:lock"), any(java.time.Duration.class))).thenReturn(true);
		assertEquals(1, service.syncDue(SERVICE_KEY));
		verify(angel).portfolio(any(), any());
	}

	@Test
	void theTickAlsoRunsTheUpstoxTasksInsideTheWindowAndNotOutsideIt() {
		java.util.concurrent.atomic.AtomicInteger ran = new java.util.concurrent.atomic.AtomicInteger();
		when(upstox.dueTasks(any(Integer.class))).thenAnswer(i -> new java.util.ArrayList<>(List.of((java.util.function.BooleanSupplier) () -> ran.incrementAndGet() > 0)));
		when(nexusCache.tryLock(eq("wealth:broker-fetch:lock"), any(java.time.Duration.class))).thenReturn(true);

		assertEquals(1, service.syncDue(SERVICE_KEY));
		assertEquals(1, ran.get());

		moving.plusMinutes(6 * 60);
		assertEquals(0, service.syncDue(SERVICE_KEY), "after the market closes");
		assertEquals(1, ran.get());
	}

	@Test
	void theTickAlsoRunsTheZerodhaTasksInsideTheWindowAndNotOutsideIt() {
		java.util.concurrent.atomic.AtomicInteger ran = new java.util.concurrent.atomic.AtomicInteger();
		when(zerodha.dueTasks(any(Integer.class))).thenAnswer(i -> new java.util.ArrayList<>(List.of((java.util.function.BooleanSupplier) () -> ran.incrementAndGet() > 0)));
		when(nexusCache.tryLock(eq("wealth:broker-fetch:lock"), any(java.time.Duration.class))).thenReturn(true);

		assertEquals(1, service.syncDue(SERVICE_KEY));
		assertEquals(1, ran.get());

		moving.plusMinutes(6 * 60);
		assertEquals(0, service.syncDue(SERVICE_KEY), "after the market closes");
		assertEquals(1, ran.get());
	}

	@Test
	void aTickWithUsersDueIsCountedAsOneRunOfTheJobAndAnIdleTickIsNot() {
		when(connections.findAll()).thenReturn(List.of(angelRow(true, true, true, OWNER)));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(), null)).when(angel).portfolio(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("acc-1")));
		ArgumentCaptor<java.util.function.BooleanSupplier> work = ArgumentCaptor.forClass(java.util.function.BooleanSupplier.class);

		service.syncDue(SERVICE_KEY);
		verify(usage).runJob(eq("broker-fetch"), work.capture());
		assertTrue(work.getValue().getAsBoolean(), "a run where every user worked is a good run");

		org.mockito.Mockito.doThrow(new IllegalStateException("Account blocked")).when(angel).portfolio(any(), any());
		assertEquals(false, work.getValue().getAsBoolean(), "a run with a failed user is a failed run");

		moving.plusMinutes(1);
		service.syncDue(SERVICE_KEY);
		verify(usage, org.mockito.Mockito.times(1)).runJob(any(), any());
	}

	@Test
	void aFailureInTheTickIsNotedOnTheUserAndNeverThrown() {		when(connections.findAll()).thenReturn(List.of(angelRow(true, true, true, OWNER)));
		org.mockito.Mockito.doThrow(new IllegalStateException("Account blocked")).when(angel).portfolio(any(), any());

		service.syncDue(SERVICE_KEY);

		assertTrue(cipher.decrypt(store.get(OWNER + "|angel-one").getCredentialEnc()).contains("Failed: Account blocked"), "the failure is noted on the user's own connection");
	}

	@Test
	void theCashInTheTradingAccountIsKeptAsAReportedBalanceOfTheDematAccountAndNeverFailsTheFetch() {
		when(connections.findAll()).thenReturn(List.of(angelRow(true, true, false, null)));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), new java.math.BigDecimal("1250.75"))).when(angel).portfolio(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("acc-9")));
		try (var header = org.mockito.Mockito.mockStatic(com.wealth.common.utils.generic.RequestHeaderUtil.class)) {
			header.when(com.wealth.common.utils.generic.RequestHeaderUtil::getUserId).thenReturn(OWNER);
			service.fetchNow(request("angel-one"));
		}
		verify(balances).insert(org.mockito.ArgumentMatchers.argThat(e -> "acc-9".equals(e.getAccountId()) && new java.math.BigDecimal("1250.75").equals(e.getBalance()) && "reported".equals(e.getStatus())
				&& OWNER.equals(e.getUserId()) && e.getNote().contains("may include margin")));

		org.mockito.Mockito.doThrow(new IllegalStateException("db down")).when(balances).insert(any());
		try (var header = org.mockito.Mockito.mockStatic(com.wealth.common.utils.generic.RequestHeaderUtil.class)) {
			header.when(com.wealth.common.utils.generic.RequestHeaderUtil::getUserId).thenReturn(OWNER);
			service.fetchNow(request("angel-one"));
		}
		verify(investments, org.mockito.Mockito.times(2)).saveBrokerHoldings(any(), eq("acc-9"), any(), anyList());
	}

	@Test
	void noCashFromTheBrokerMeansNoBalanceIsWritten() {
		when(connections.findAll()).thenReturn(List.of(angelRow(true, true, false, null)));
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), null)).when(angel).portfolio(any(), any());
		when(accounts.findByUser(any())).thenReturn(List.of(account("acc-9")));
		try (var header = org.mockito.Mockito.mockStatic(com.wealth.common.utils.generic.RequestHeaderUtil.class)) {
			header.when(com.wealth.common.utils.generic.RequestHeaderUtil::getUserId).thenReturn(OWNER);
			service.fetchNow(request("angel-one"));
		}
		verify(balances, never()).insert(any());
	}

	// ---- the timed fetch: BFF tick once a minute, market window, per-user interval, holiday guard ----

	private void oneUserWithAutoFetch(int intervalMinutes) {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		if (intervalMinutes != 0) {
			jobs.set(job(true, intervalMinutes, List.of(1, 5, 10, 15, 30, 60), 3, 30));
		}
		service.userSave(login("k1", "A1", "1234", "JBSWY3DP", "00:11", true));
		when(accounts.findByUser(any())).thenReturn(List.of(account("demat-1")));
	}

	private void brokerShows(String lastPrice) {
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", lastPrice)), null)).when(angel).portfolio(any(), any());
	}

	@Test
	void theTickIsRefusedWithoutTheServiceKeyAndDoesNothing() {
		oneUserWithAutoFetch(0);
		brokerShows("100");
		assertEquals(BaseError.SERVICE_KEY_REJECTED, codeOf(() -> service.syncDue(null)));
		assertEquals(BaseError.SERVICE_KEY_REJECTED, codeOf(() -> service.syncDue("another-key")));
		verify(angel, never()).portfolio(any(), any());
		verify(nexusCache, never()).tryLock(any(), any(java.time.Duration.class));
	}

	@Test
	void theTickDoesNothingOutsideMarketHoursAndOnWeekends() {
		oneUserWithAutoFetch(0);
		brokerShows("100");
		for (String time : List.of("2026-12-01T09:14:00", "2026-12-01T15:31:00", "2026-12-01T18:30:00", "2026-12-01T02:00:00", "2026-12-05T11:00:00", "2026-12-06T11:00:00")) {
			moving.set(time);
			assertEquals(0, service.syncDue(SERVICE_KEY), time);
		}
		verify(angel, never()).portfolio(any(), any());
		verify(nexusCache, never()).tryLock(any(), any(java.time.Duration.class));

		moving.set("2026-12-01T09:15:00");
		assertEquals(1, service.syncDue(SERVICE_KEY), "the window opens at 09:15");
		oneUserWithAutoFetch(1);
		moving.set("2026-12-01T15:30:00");
		assertEquals(1, service.syncDue(SERVICE_KEY), "and includes 15:30");
	}

	@Test
	void eachUserIsFetchedOnlyWhenTheirOwnIntervalHasPassed() {
		oneUserWithAutoFetch(30);
		brokerShows("100");
		assertEquals(1, service.syncDue(SERVICE_KEY), "the first fetch is due at once");

		moving.plusMinutes(10);
		assertEquals(0, service.syncDue(SERVICE_KEY));
		moving.plusMinutes(19);
		assertEquals(0, service.syncDue(SERVICE_KEY), "29 minutes is not yet 30");
		brokerShows("101");
		moving.plusMinutes(1);
		assertEquals(1, service.syncDue(SERVICE_KEY), "30 minutes has passed");
		verify(angel, org.mockito.Mockito.times(2)).portfolio(any(), any());
	}

	@Test
	void theDefaultIntervalIsTenMinutesAndAOneMinuteIntervalFetchesEveryTick() {
		oneUserWithAutoFetch(0);
		assertEquals(10, service.userStatus().getIntervalMinutes());
		brokerShows("100");
		service.syncDue(SERVICE_KEY);
		moving.plusMinutes(9);
		assertEquals(0, service.syncDue(SERVICE_KEY));
		moving.plusMinutes(1);
		brokerShows("101");
		assertEquals(1, service.syncDue(SERVICE_KEY));

		jobs.set(job(true, 1, List.of(1, 5, 10, 15, 30, 60), 3, 30));
		assertEquals(1, service.userStatus().getIntervalMinutes());
		moving.plusMinutes(1);
		brokerShows("102");
		assertEquals(1, service.syncDue(SERVICE_KEY));
		moving.plusMinutes(1);
		brokerShows("103");
		assertEquals(1, service.syncDue(SERVICE_KEY));
	}

	@Test
	void anIntervalSentWithTheLoginIsIgnoredBecauseTheAdminsJobSettingDecides() {
		oneUserWithAutoFetch(15);
		assertEquals(15, service.userStatus().getIntervalMinutes());
		for (int sent : new int[] { -5, 1, 7, 61 }) {
			var save = login("", "", "", "", "", false);
			save.setIntervalMinutes(sent);
			assertEquals(15, service.userSave(save).getIntervalMinutes(), "interval " + sent);
		}
		assertTrue(service.userStatus().isAutoFetch(), "a complete login is fetched whatever the old switch said");
	}

	@Test
	void identicalHoldingsOverHalfAnHourPauseTheUserForTheRestOfTheDayAndTheNextDayStartsAgain() {
		oneUserWithAutoFetch(10);
		brokerShows("100");
		assertEquals(1, service.syncDue(SERVICE_KEY));
		moving.plusMinutes(10);
		assertEquals(1, service.syncDue(SERVICE_KEY));
		moving.plusMinutes(10);
		assertEquals(1, service.syncDue(SERVICE_KEY));
		moving.plusMinutes(10);
		assertEquals(1, service.syncDue(SERVICE_KEY), "the fourth run, 30 minutes after the first, sees the same and pauses");

		moving.plusMinutes(10);
		assertEquals(0, service.syncDue(SERVICE_KEY), "paused for the day");
		moving.plusMinutes(60);
		assertEquals(0, service.syncDue(SERVICE_KEY));
		verify(angel, org.mockito.Mockito.times(4)).portfolio(any(), any());

		moving.set("2026-12-02T09:20:00");
		assertEquals(1, service.syncDue(SERVICE_KEY), "the next weekday fetches again");
	}

	@Test
	void threeQuickRunsWithTheSameHoldingsDoNotPauseBecauseHalfAnHourHasNotPassed() {
		oneUserWithAutoFetch(5);
		brokerShows("100");
		for (int run = 0; run < 6; run++) {
			assertEquals(1, service.syncDue(SERVICE_KEY), "run at minute " + run * 5 + " (six runs, the same holdings, 25 minutes)");
			moving.plusMinutes(5);
		}
		assertEquals(1, service.syncDue(SERVICE_KEY), "30 minutes after the first run: this one still runs and then pauses");
		moving.plusMinutes(5);
		assertEquals(0, service.syncDue(SERVICE_KEY));
	}

	@Test
	void aChangedPriceStartsTheHolidayCountAgain() {
		oneUserWithAutoFetch(10);
		brokerShows("100");
		service.syncDue(SERVICE_KEY);
		moving.plusMinutes(10);
		service.syncDue(SERVICE_KEY);
		moving.plusMinutes(10);
		brokerShows("100.5");
		service.syncDue(SERVICE_KEY);
		moving.plusMinutes(10);
		assertEquals(1, service.syncDue(SERVICE_KEY), "10 minutes after the change");
		moving.plusMinutes(10);
		assertEquals(1, service.syncDue(SERVICE_KEY), "20 minutes after the change: the same price again, but the count began at the change");
		moving.plusMinutes(10);
		assertEquals(1, service.syncDue(SERVICE_KEY), "30 minutes after the change: this run still happens and then pauses");
		moving.plusMinutes(10);
		assertEquals(0, service.syncDue(SERVICE_KEY), "paused");
	}

	@Test
	void aFailedFetchWaitsForTheNextIntervalInsteadOfRetryingEveryMinute() {
		oneUserWithAutoFetch(10);
		org.mockito.Mockito.doThrow(new IllegalStateException("Angel One could not be reached")).when(angel).portfolio(any(), any());
		assertEquals(1, service.syncDue(SERVICE_KEY));
		moving.plusMinutes(1);
		assertEquals(0, service.syncDue(SERVICE_KEY));
		moving.plusMinutes(9);
		assertEquals(1, service.syncDue(SERVICE_KEY));
		verify(angel, org.mockito.Mockito.times(2)).portfolio(any(), any());
	}

	@Test
	void theCashIsSavedOnlyWhenItChangedSinceTheLatestBalance() {
		oneUserWithAutoFetch(1);
		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), new BigDecimal("1250.75"))).when(angel).portfolio(any(), any());
		assertEquals(1, service.syncDue(SERVICE_KEY));
		verify(balances, org.mockito.Mockito.times(1)).insert(any());

		com.wealth.bss.common.model.entity.WealthAccountBalanceEntity latest = new com.wealth.bss.common.model.entity.WealthAccountBalanceEntity();
		latest.setAccountId("demat-1");
		latest.setBalance(new BigDecimal("1250.750"));
		when(balances.findLatestByUser(any())).thenReturn(List.of(latest));
		moving.plusMinutes(1);
		service.syncDue(SERVICE_KEY);
		verify(balances, org.mockito.Mockito.times(1)).insert(any());

		org.mockito.Mockito.doReturn(new AngelOneClient.Portfolio(List.of(holding("LT-EQ", "NSE", "1", "1", "1")), new BigDecimal("900"))).when(angel).portfolio(any(), any());
		moving.plusMinutes(1);
		service.syncDue(SERVICE_KEY);
		verify(balances, org.mockito.Mockito.times(2)).insert(any());
	}

	private static com.wealth.bss.config.JobSettings.Values job(boolean enabled, int defaultMinutes, List<Integer> minutes, int runs, int holidayMinutes) {
		return new com.wealth.bss.config.JobSettings.Values(enabled, defaultMinutes, minutes, runs, holidayMinutes);
	}

	@Test
	void whenAnAdminSwitchesTheJobOffNothingIsFetchedAndTheLockIsNotTaken() {
		oneUserWithAutoFetch(0);
		brokerShows("100");
		jobs.set(job(false, 10, List.of(1, 5, 10, 15, 30, 60), 3, 30));
		assertEquals(0, service.syncDue(SERVICE_KEY));
		verify(angel, never()).portfolio(any(), any());
		verify(nexusCache, never()).tryLock(any(), any(java.time.Duration.class));
		assertEquals(false, service.userStatus().isJobOn());

		jobs.set(job(true, 10, List.of(1, 5, 10, 15, 30, 60), 3, 30));
		assertEquals(1, service.syncDue(SERVICE_KEY), "switched on again, the user is due");
		assertTrue(service.userStatus().isJobOn());
	}

	@Test
	void theIntervalComesFromTheAdminSettingsAndFollowsAChangeAtOnce() {
		jobs.set(job(true, 15, List.of(5, 15), 3, 30));
		oneUserWithAutoFetch(0);
		var status = service.userStatus();
		assertEquals(15, status.getIntervalMinutes(), "the admin's default");
		assertEquals(List.of(5, 15), status.getIntervalOptions());

		jobs.set(job(true, 5, List.of(5, 15), 3, 30));
		assertEquals(5, service.userStatus().getIntervalMinutes());
	}

	@Test
	void theHolidayGuardUsesTheAdminsRunsAndMinutes() {
		jobs.set(job(true, 5, List.of(5), 2, 10));
		oneUserWithAutoFetch(0);
		brokerShows("100");
		assertEquals(1, service.syncDue(SERVICE_KEY));
		moving.plusMinutes(5);
		assertEquals(1, service.syncDue(SERVICE_KEY), "second run, 5 minutes in");
		moving.plusMinutes(5);
		assertEquals(1, service.syncDue(SERVICE_KEY), "third run, 10 minutes in: this one still runs and then pauses");
		moving.plusMinutes(5);
		assertEquals(0, service.syncDue(SERVICE_KEY), "paused");
	}

	// ---- price history from Angel One: common market data, admin only, every stock anyone holds ----

	private static final java.time.ZoneId IST = java.time.ZoneId.of("Asia/Kolkata");

	private BrokerSyncServiceImple historyService(String isoIstTime) {
		java.time.Clock clock = java.time.Clock.fixed(java.time.ZonedDateTime.parse(isoIstTime + "+05:30[Asia/Kolkata]").toInstant(), IST);
		return new BrokerSyncServiceImple(context, connections, accounts, investments, cipher, angel, yahoo, thirdParty, nexusCache, usage, nexusRead, balances, users, zerodha, upstox, indstocks, groww, stockList, jobs, clock, 0L, new long[] { 0L, 0L, 0L }, Runnable::run, SERVICE_KEY);
	}

	private BrokerSyncServiceImple readyForHistory(String isoIstTime) {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		BrokerSyncServiceImple history = historyService(isoIstTime);
		history.userSave(login("k", "A1", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doReturn("jwt").when(angel).login(any(), any());
		return history;
	}

	private static AngelOneClient.Candle candle(String day, String close) {
		return new AngelOneClient.Candle(java.time.LocalDate.parse(day), new BigDecimal(close));
	}

	private static com.wealth.bss.common.model.entity.WealthInstrumentEntity instrument(String id, String symbol) {
		com.wealth.bss.common.model.entity.WealthInstrumentEntity entity = new com.wealth.bss.common.model.entity.WealthInstrumentEntity();
		entity.setId(id);
		entity.setSymbol(symbol);
		entity.setExchange("NSE");
		return entity;
	}

	// the stocks anyone holds (what is fetched) and the stocks of the signed-in login itself (where the tokens come from)
	private void stocksHeld(List<com.wealth.bss.common.model.entity.WealthInstrumentEntity> everyone, List<Holding> ownHoldings) {
		when(investments.findHeldInstruments()).thenReturn(everyone);
		org.mockito.Mockito.doReturn(ownHoldings).when(angel).holdingsWith(any(), any(), any());
	}

	private static com.wealth.bss.common.model.entity.WealthPriceHistorySummaryEntity stored(int days, String lastIstDay) {
		com.wealth.bss.common.model.entity.WealthPriceHistorySummaryEntity have = new com.wealth.bss.common.model.entity.WealthPriceHistorySummaryEntity();
		have.setDays(days);
		have.setLastAsOf(java.sql.Timestamp.from(java.time.ZonedDateTime.parse(lastIstDay + "T15:30:00+05:30[Asia/Kolkata]").toInstant()));
		return have;
	}

	private static WealthPriceHistoryRowEntity summaryRow(int days, String lastUtc) {
		WealthPriceHistoryRowEntity row = new WealthPriceHistoryRowEntity();
		row.setSymbol("HAL");
		row.setDays(days);
		row.setLastAsOf(lastUtc == null ? null : java.sql.Timestamp.from(java.time.Instant.parse(lastUtc)));
		return row;
	}

	@SuppressWarnings("unchecked")
	@Test
	void aPriceHistoryFetchStoresEachStocksClosesAtTheCloseTimeAndKeepsTodayOutWhileTheMarketIsOpen() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T12:00:00");
		stocksHeld(List.of(instrument("inst-hal", "HAL"), instrument("inst-bel", "BEL")), List.of(holding("HAL-EQ", "NSE", "5", "1", "1"), holding("BEL-EQ", "NSE", "3", "1", "1")));
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-26", "100"), candle("2026-11-27", "101.5"), candle("2026-11-30", "102"), candle("2026-12-01", "103"))).when(angel)
				.dailyCloses(any(), any(), eq("jwt"), any(), any(), any(), any());
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(2);
		when(investments.findPriceHistoryAll("angel-one-eod")).thenReturn(List.of(summaryRow(285, "2026-11-27T10:00:00Z")));

		var result = history.priceHistoryStart();

		assertEquals(2, result.getStocks());
		assertEquals(2, result.getFetched());
		assertEquals(0, result.getFailed());
		assertEquals(4, result.getStored());
		assertEquals(285, result.getDays());
		assertEquals(java.sql.Timestamp.from(java.time.Instant.parse("2026-11-27T10:00:00Z")), result.getLast());
		assertEquals("2 stocks: 4 daily closes stored", result.getNote());
		ArgumentCaptor<List<java.sql.Timestamp>> asOf = ArgumentCaptor.forClass(List.class);
		ArgumentCaptor<List<BigDecimal>> prices = ArgumentCaptor.forClass(List.class);
		verify(investments).saveInstrumentPrices(eq("owner"), eq("inst-hal"), eq("angel-one-eod"), asOf.capture(), prices.capture());
		assertEquals(List.of(java.sql.Timestamp.from(java.time.Instant.parse("2026-11-26T10:00:00Z")), java.sql.Timestamp.from(java.time.Instant.parse("2026-11-27T10:00:00Z"))), asOf.getValue(),
				"each close is stamped 15:30 Indian time; today (market open) and a future day are left out");
		assertEquals(List.of(new BigDecimal("100"), new BigDecimal("101.5")), prices.getValue());
		verify(angel, org.mockito.Mockito.times(2)).dailyCloses(any(), any(), eq("jwt"), eq("NSE"), eq("1"), eq(java.time.LocalDate.of(2026, 11, 30).minusDays(1825)), eq(java.time.LocalDate.of(2026, 11, 30)));
	}

	@SuppressWarnings("unchecked")
	@Test
	void afterTheMarketsFinalMinutesTodaysCloseIsKept() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		stocksHeld(List.of(instrument("inst-hal", "HAL")), List.of(holding("HAL-EQ", "NSE", "5", "1", "1")));
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-27", "101"), candle("2026-11-30", "102"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(2);

		history.priceHistoryStart();

		ArgumentCaptor<List<java.sql.Timestamp>> asOf = ArgumentCaptor.forClass(List.class);
		verify(investments).saveInstrumentPrices(any(), any(), any(), asOf.capture(), anyList());
		assertEquals(2, asOf.getValue().size());
		assertEquals(java.sql.Timestamp.from(java.time.Instant.parse("2026-11-30T10:00:00Z")), asOf.getValue().get(1));
	}

	@Test
	void aStockNobodyOwnsInThisLoginGetsItsTokenFromAngelOnesSearchAndAStockWithNoTokenIsCounted() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		stocksHeld(List.of(instrument("inst-hal", "HAL"), instrument("inst-ongc", "ONGC"), instrument("inst-gone", "GONE")), List.of(holding("HAL-EQ", "NSE", "5", "1", "1")));
		org.mockito.Mockito.doReturn("9999").when(angel).shareToken(any(), any(), eq("jwt"), eq("NSE"), eq("ONGC"));
		org.mockito.Mockito.doReturn(null).when(angel).shareToken(any(), any(), eq("jwt"), eq("NSE"), eq("GONE"));
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-27", "101"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(1);

		var result = history.priceHistoryStart();

		verify(angel, never()).shareToken(any(), any(), any(), any(), eq("HAL"));
		verify(angel).dailyCloses(any(), any(), eq("jwt"), eq("NSE"), eq("1"), any(), any());
		verify(angel).dailyCloses(any(), any(), eq("jwt"), eq("NSE"), eq("9999"), any(), any());
		assertEquals(3, result.getStocks());
		assertEquals(2, result.getFetched());
		assertEquals(1, result.getFailed());
		assertEquals("3 stocks: 2 daily closes stored; no history for GONE. Fetch again to try them again", result.getNote());
	}

	@Test
	void aStockWithNoHistoryOrARefusalIsCountedAndTheOthersGoOn() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		stocksHeld(List.of(instrument("inst-hal", "HAL"), instrument("inst-bel", "BEL"), instrument("inst-lt", "LT")),
				List.of(holding("HAL-EQ", "NSE", "5", "1", "1"), holding("BEL-EQ", "NSE", "3", "1", "1"), holding("LT-EQ", "NSE", "1", "1", "1")));
		org.mockito.Mockito.doThrow(new IllegalStateException("Invalid Token")).doReturn(List.of(candle("2026-11-27", "101"))).doReturn(List.of()).when(angel)
				.dailyCloses(any(), any(), any(), any(), any(), any(), any());
		when(investments.saveInstrumentPrices(any(), eq("inst-bel"), any(), anyList(), anyList())).thenReturn(1);

		var result = history.priceHistoryStart();

		assertEquals(3, result.getStocks());
		assertEquals(1, result.getFetched());
		assertEquals(2, result.getFailed());
		assertEquals(1, result.getStored());
		assertEquals("3 stocks: 1 daily closes stored; no history for HAL, LT. Fetch again to try them again", result.getNote());
		verify(investments, never()).saveInstrumentPrices(any(), eq("inst-hal"), any(), anyList(), anyList());
	}

	@Test
	void whenAngelOneRefusesAStockYahooIsTriedAndAWorkingAnswerStillStoresIt() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		BrokerSyncServiceImple history = historyService("2026-11-30T16:00:00");
		history.userSave(login("k", "A1", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doReturn("jwt").when(angel).login(any(), any());
		stocksHeld(List.of(instrument("inst-hal", "HAL")), List.of(holding("HAL-EQ", "NSE", "5", "1", "1")));
		org.mockito.Mockito.doThrow(new IllegalStateException("Invalid Token")).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		when(yahoo.dailyCloses(eq("https://query1.finance.yahoo.com"), eq("HAL.NS"), any(), any())).thenReturn(List.of(candle("2026-11-27", "101")));
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(1);

		var result = history.priceHistoryStart();

		assertEquals(1, result.getFetched());
		assertEquals(0, result.getFailed());
		assertEquals(1, result.getStored());
	}

	@Test
	void whenYahooAlsoHasNothingOrNoYahooConnectionIsConfiguredTheStockStillFails() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		BrokerSyncServiceImple history = historyService("2026-11-30T16:00:00");
		history.userSave(login("k", "A1", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doReturn("jwt").when(angel).login(any(), any());
		stocksHeld(List.of(instrument("inst-hal", "HAL")), List.of(holding("HAL-EQ", "NSE", "5", "1", "1")));
		org.mockito.Mockito.doThrow(new IllegalStateException("Invalid Token")).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		when(yahoo.dailyCloses(any(), any(), any(), any())).thenReturn(List.of());

		assertEquals(1, history.priceHistoryStart().getFailed(), "an empty Yahoo answer leaves the stock failed, as without a fallback");

		org.mockito.Mockito.clearInvocations(yahoo);
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(false)));
		assertEquals(1, history.priceHistoryStart().getFailed(), "a disabled Yahoo connection is never called");
		verify(yahoo, never()).dailyCloses(any(), eq("HAL.NS"), any(), any());
	}

	private WealthConnectionEntity yahooRow(boolean enabled) {
		WealthConnectionEntity row = new WealthConnectionEntity();
		row.setProvider("yahoo");
		row.setBaseUrl("https://query1.finance.yahoo.com");
		row.setEnabled(enabled);
		return row;
	}

	private static com.wealth.bss.common.model.entity.WealthInstrumentEntity manualInstrument(String id, String symbol, String name, String assetClass, String currency) {
		com.wealth.bss.common.model.entity.WealthInstrumentEntity entity = new com.wealth.bss.common.model.entity.WealthInstrumentEntity();
		entity.setId(id);
		entity.setSymbol(symbol);
		entity.setName(name);
		entity.setAssetClass(assetClass);
		entity.setCurrency(currency);
		return entity;
	}

	@SuppressWarnings("unchecked")
	@Test
	void aUsShareIsStoredInItsOwnCurrencyWithTheDaysUsdToInrRateAlongside() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		stocksHeld(List.of(), List.of());
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		when(investments.findManualPriceInstruments()).thenReturn(List.of(manualInstrument("inst-nvda", "NVDA", "Nvidia", "us_equity", "USD")));
		when(yahoo.dailyCloses(eq("https://query1.finance.yahoo.com"), eq("NVDA"), any(), any())).thenReturn(List.of(candle("2026-11-25", "148"), candle("2026-11-27", "150")));
		when(yahoo.dailyCloses(eq("https://query1.finance.yahoo.com"), eq("INR=X"), any(), any())).thenReturn(List.of(candle("2026-11-27", "84.5")));
		when(investments.saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList())).thenReturn(1);

		history.priceHistoryStart();

		ArgumentCaptor<List<java.sql.Timestamp>> asOf = ArgumentCaptor.forClass(List.class);
		ArgumentCaptor<List<BigDecimal>> prices = ArgumentCaptor.forClass(List.class);
		ArgumentCaptor<List<BigDecimal>> fx = ArgumentCaptor.forClass(List.class);
		verify(investments).saveInstrumentPricesWithFx(eq(WealthServiceConstants.ACTOR_OWNER), eq("inst-nvda"), eq("yahoo"), asOf.capture(), prices.capture(), fx.capture());
		assertEquals(List.of(java.sql.Timestamp.from(java.time.ZonedDateTime.parse("2026-11-28T02:30:00+05:30[Asia/Kolkata]").toInstant())), asOf.getValue(),
				"only the newest finished day, stamped when New York closed (16:00 there)");
		assertEquals(0, new BigDecimal("150").compareTo(prices.getValue().get(0)));
		assertEquals(0, new BigDecimal("84.5").compareTo(fx.getValue().get(0)));
		// Yahoo is asked up to the last finished day (yesterday), never for today
		verify(yahoo).dailyCloses(any(), eq("NVDA"), eq(java.time.LocalDate.parse("2026-11-15")), eq(java.time.LocalDate.parse("2026-11-29")));
		verify(yahoo, org.mockito.Mockito.times(1)).dailyCloses(any(), eq("INR=X"), any(), any());
	}

	// New York closes at 02:30 and currencies at 05:30 in India: a bar is stored only from 06:00 the next morning, because a stored price is never corrected afterwards.
	@SuppressWarnings("unchecked")
	@Test
	void aBarOfADayThatIsStillTradingIsNeverStoredOnlyAFinishedOne() {
		when(investments.findManualPriceInstruments()).thenReturn(List.of(manualInstrument("inst-nvda", "NVDA", "Nvidia", "us_equity", "USD")));
		when(yahoo.dailyCloses(any(), eq("NVDA"), any(), any())).thenReturn(List.of(candle("2026-11-30", "150"), candle("2026-12-01", "155"), candle("2026-12-02", "999")));
		when(yahoo.dailyCloses(any(), eq("INR=X"), any(), any())).thenReturn(List.of(candle("2026-11-30", "84"), candle("2026-12-01", "85"), candle("2026-12-02", "99")));
		when(investments.saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList())).thenReturn(1);
		String[][] cases = { { "2026-12-01T21:30:00", "150", "84" }, { "2026-12-02T03:00:00", "150", "84" }, { "2026-12-02T07:00:00", "155", "85" } };
		for (String[] at : cases) {
			BrokerSyncServiceImple history = readyForHistory(at[0]);
			stocksHeld(List.of(), List.of());
			when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
			org.mockito.Mockito.clearInvocations(investments);

			history.priceHistoryStart();

			ArgumentCaptor<List<BigDecimal>> prices = ArgumentCaptor.forClass(List.class);
			ArgumentCaptor<List<BigDecimal>> fx = ArgumentCaptor.forClass(List.class);
			verify(investments).saveInstrumentPricesWithFx(any(), eq("inst-nvda"), eq("yahoo"), anyList(), prices.capture(), fx.capture());
			assertEquals(0, new BigDecimal(at[1]).compareTo(prices.getValue().get(0)), "the share's close stored at " + at[0]);
			assertEquals(0, new BigDecimal(at[2]).compareTo(fx.getValue().get(0)), "the rate stored at " + at[0]);
		}
	}

	private static com.wealth.bss.common.model.entity.WealthDailyCloseEntity entered(String isoIstTime, String price) {
		com.wealth.bss.common.model.entity.WealthDailyCloseEntity entity = new com.wealth.bss.common.model.entity.WealthDailyCloseEntity();
		entity.setAsOf(java.sql.Timestamp.from(java.time.ZonedDateTime.parse(isoIstTime + "+05:30[Asia/Kolkata]").toInstant()));
		entity.setPrice(new BigDecimal(price));
		return entity;
	}

	// Futures leave out India's import duty (15-20% under the provider's rate): a metal follows India's ETF from the owner's own last price instead.
	@SuppressWarnings("unchecked")
	@Test
	void goldAndSilverFollowIndiasEtfFromThePriceTheOwnerLastEntered() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		stocksHeld(List.of(), List.of());
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		when(investments.findManualPriceInstruments()).thenReturn(
				List.of(manualInstrument("inst-gold", "PAYTM-GOLD", "paytm-gold", "precious_metal", "INR"), manualInstrument("inst-silver", "PAYTM-SILVER", "paytm-silver", "precious_metal", "INR")));
		// the newest entry is the starting point, not an older one
		when(investments.findDailyCloses("inst-gold", "manual")).thenReturn(List.of(entered("2026-11-24T11:00:00", "12000"), entered("2026-11-25T11:32:00", "13000")));
		when(investments.findDailyCloses("inst-silver", "manual")).thenReturn(List.of(entered("2026-11-25T11:58:00", "160")));
		when(yahoo.dailyCloses(any(), eq("GOLDBEES.NS"), any(), any()))
				.thenReturn(List.of(candle("2026-11-24", "100"), candle("2026-11-25", "104"), candle("2026-11-26", "105"), candle("2026-11-27", "106.08"), candle("2026-11-30", "999")));
		when(yahoo.dailyCloses(any(), eq("SILVERBEES.NS"), any(), any())).thenReturn(List.of(candle("2026-11-25", "150"), candle("2026-11-27", "147")));
		when(investments.saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList())).thenReturn(1);

		history.priceHistoryStart();

		ArgumentCaptor<List<java.sql.Timestamp>> asOf = ArgumentCaptor.forClass(List.class);
		ArgumentCaptor<List<BigDecimal>> prices = ArgumentCaptor.forClass(List.class);
		ArgumentCaptor<List<BigDecimal>> fx = ArgumentCaptor.forClass(List.class);
		verify(investments).saveInstrumentPricesWithFx(eq(WealthServiceConstants.ACTOR_OWNER), eq("inst-gold"), eq("yahoo"), asOf.capture(), prices.capture(), fx.capture());
		assertEquals(List.of(java.sql.Timestamp.from(java.time.ZonedDateTime.parse("2026-11-27T15:30:00+05:30[Asia/Kolkata]").toInstant())), asOf.getValue(), "the ETF's newest finished day");
		assertEquals(0, new BigDecimal("13260").compareTo(prices.getValue().get(0)), "13000 moved by 106.08 / 104, the ETF's move since the day of the entry");
		assertEquals(java.util.Collections.singletonList(null), fx.getValue(), "a rupee price carries no exchange rate");
		verify(investments).saveInstrumentPricesWithFx(eq(WealthServiceConstants.ACTOR_OWNER), eq("inst-silver"), eq("yahoo"), anyList(), prices.capture(), anyList());
		assertEquals(0, new BigDecimal("156.8").compareTo(prices.getValue().get(0)), "160 moved by 147 / 150");
		// asked from before the day of the entry up to the last finished day, and never for a futures price
		verify(yahoo).dailyCloses(any(), eq("GOLDBEES.NS"), eq(java.time.LocalDate.parse("2026-11-11")), eq(java.time.LocalDate.parse("2026-11-29")));
		// the last finished day is a Sunday: it has no hourly bars either, so Friday's close stands
		verify(yahoo).lastTradeOfDay(any(), eq("GOLDBEES.NS"), eq(java.time.LocalDate.parse("2026-11-29")));
		verify(yahoo, never()).lastTradeOfDay(any(), eq("GOLDBEES.NS"), eq(java.time.LocalDate.parse("2026-11-25")));
		verify(yahoo, never()).dailyCloses(any(), eq("GC=F"), any(), any());
		verify(yahoo, never()).dailyCloses(any(), eq("SI=F"), any(), any());
		verify(yahoo, never()).dailyCloses(any(), eq("INR=X"), any(), any());
	}

	@Test
	void aMetalKeepsThePriceTheOwnerEnteredWhileThereIsNothingNewerToFollow() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		stocksHeld(List.of(), List.of());
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		when(investments.findManualPriceInstruments()).thenReturn(List.of(manualInstrument("inst-none", "PAYTM-GOLD", "never entered", "precious_metal", "INR"),
				manualInstrument("inst-today", "MMTC-GOLD", "entered today", "precious_metal", "INR"), manualInstrument("inst-friday", "PAYTM-SILVER", "entered on the last ETF day", "precious_metal", "INR"),
				manualInstrument("inst-early", "SAFE-GOLD", "entered before any ETF day asked for", "precious_metal", "INR"), manualInstrument("inst-other", "PLATINUM", "neither metal", "precious_metal", "INR")));
		when(investments.findDailyCloses("inst-today", "manual")).thenReturn(List.of(entered("2026-11-30T10:00:00", "13000")));
		when(investments.findDailyCloses("inst-friday", "manual")).thenReturn(List.of(entered("2026-11-27T10:00:00", "160")));
		when(investments.findDailyCloses("inst-early", "manual")).thenReturn(List.of(entered("2026-11-20T10:00:00", "12500")));
		when(investments.findDailyCloses("inst-other", "manual")).thenReturn(List.of(entered("2026-11-20T10:00:00", "3000")));
		// silver: the ETF has not traded since the day of the entry (a weekend). gold: Yahoo has no day on or before the entry to measure from.
		when(yahoo.dailyCloses(any(), eq("SILVERBEES.NS"), any(), any())).thenReturn(List.of(candle("2026-11-26", "150"), candle("2026-11-27", "147")));
		when(yahoo.dailyCloses(any(), eq("GOLDBEES.NS"), any(), any())).thenReturn(List.of(candle("2026-11-26", "105"), candle("2026-11-27", "106")));

		history.priceHistoryStart();

		verify(investments, never()).saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList());
		verify(yahoo, org.mockito.Mockito.times(1)).dailyCloses(any(), eq("GOLDBEES.NS"), any(), any());
		verify(investments, never()).findDailyCloses("inst-other", "manual");
	}

	// Seen on 9 Dec 2026: Yahoo's daily bars had no 8 Dec for the gold and silver ETFs, though both traded. Its hourly bars had the day.
	@SuppressWarnings("unchecked")
	@Test
	void aDayYahoosDailyBarsLeaveOutIsReadFromItsHourlyBarsAndNeverReplacedByTheDayBefore() {
		BrokerSyncServiceImple history = readyForHistory("2026-12-10T07:30:00");
		stocksHeld(List.of(), List.of());
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		when(investments.findManualPriceInstruments()).thenReturn(
				List.of(manualInstrument("inst-gold", "PAYTM-GOLD", "paytm-gold", "precious_metal", "INR"), manualInstrument("inst-silver", "PAYTM-SILVER", "paytm-silver", "precious_metal", "INR")));
		when(investments.findDailyCloses("inst-gold", "manual")).thenReturn(List.of(entered("2026-12-08T11:32:00", "13000")));
		when(investments.findDailyCloses("inst-silver", "manual")).thenReturn(List.of(entered("2026-12-07T11:28:00", "160")));
		// gold: no daily bar for the day of the entry. silver: none for the last finished day.
		when(yahoo.dailyCloses(any(), eq("GOLDBEES.NS"), any(), any())).thenReturn(List.of(candle("2026-12-07", "110"), candle("2026-12-09", "107.1")));
		when(yahoo.dailyCloses(any(), eq("SILVERBEES.NS"), any(), any())).thenReturn(List.of(candle("2026-12-04", "140"), candle("2026-12-07", "150")));
		when(yahoo.lastTradeOfDay(any(), eq("GOLDBEES.NS"), eq(java.time.LocalDate.parse("2026-12-08")))).thenReturn(new BigDecimal("105"));
		when(yahoo.lastTradeOfDay(any(), eq("SILVERBEES.NS"), eq(java.time.LocalDate.parse("2026-12-09")))).thenReturn(new BigDecimal("147"));
		when(investments.saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList())).thenReturn(1);

		history.priceHistoryStart();

		ArgumentCaptor<List<java.sql.Timestamp>> asOf = ArgumentCaptor.forClass(List.class);
		ArgumentCaptor<List<BigDecimal>> prices = ArgumentCaptor.forClass(List.class);
		verify(investments).saveInstrumentPricesWithFx(any(), eq("inst-gold"), eq("yahoo"), anyList(), prices.capture(), anyList());
		assertEquals(0, new BigDecimal("13260").compareTo(prices.getValue().get(0)), "13000 moved by 107.1 / 105, the day of the entry itself; from the day before (110) it would be 12657.27");
		verify(investments).saveInstrumentPricesWithFx(any(), eq("inst-silver"), eq("yahoo"), asOf.capture(), prices.capture(), anyList());
		assertEquals(0, new BigDecimal("156.8").compareTo(prices.getValue().get(0)), "160 moved by 147 / 150");
		assertEquals(List.of(java.sql.Timestamp.from(java.time.ZonedDateTime.parse("2026-12-09T15:30:00+05:30[Asia/Kolkata]").toInstant())), asOf.getValue(), "stamped on the day read by the hour");
		// a day that has its daily bar is never asked for by the hour
		verify(yahoo, never()).lastTradeOfDay(any(), eq("GOLDBEES.NS"), eq(java.time.LocalDate.parse("2026-12-09")));
		verify(yahoo, never()).lastTradeOfDay(any(), eq("SILVERBEES.NS"), eq(java.time.LocalDate.parse("2026-12-07")));
	}

	@SuppressWarnings("unchecked")
	@Test
	void anEntryOlderThanYahoosHourlyBarsIsMeasuredFromTheDailyBarsAndARefusedHourlyRequestStoresNothing() {
		BrokerSyncServiceImple history = readyForHistory("2026-12-10T07:30:00");
		stocksHeld(List.of(), List.of());
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		when(investments.findManualPriceInstruments()).thenReturn(List.of(manualInstrument("inst-old", "PAYTM-GOLD", "entered on a Saturday in 2024", "precious_metal", "INR"),
				manualInstrument("inst-refused", "PAYTM-SILVER", "paytm-silver", "precious_metal", "INR")));
		when(investments.findDailyCloses("inst-old", "manual")).thenReturn(List.of(entered("2024-06-01T10:00:00", "7000")));
		when(investments.findDailyCloses("inst-refused", "manual")).thenReturn(List.of(entered("2026-12-08T11:28:00", "160")));
		when(yahoo.dailyCloses(any(), eq("GOLDBEES.NS"), any(), any())).thenReturn(List.of(candle("2024-05-31", "60"), candle("2026-12-09", "105")));
		when(yahoo.dailyCloses(any(), eq("SILVERBEES.NS"), any(), any())).thenReturn(List.of(candle("2026-12-07", "150"), candle("2026-12-09", "147")));
		when(yahoo.lastTradeOfDay(any(), eq("SILVERBEES.NS"), any())).thenThrow(new IllegalStateException("Yahoo refused the request (HTTP 429)"));
		when(investments.saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList())).thenReturn(1);

		history.priceHistoryStart();

		ArgumentCaptor<List<BigDecimal>> prices = ArgumentCaptor.forClass(List.class);
		verify(investments).saveInstrumentPricesWithFx(any(), eq("inst-old"), eq("yahoo"), anyList(), prices.capture(), anyList());
		assertEquals(0, new BigDecimal("12250").compareTo(prices.getValue().get(0)), "7000 moved by 105 / 60, from the close before that Saturday");
		verify(yahoo, never()).lastTradeOfDay(any(), eq("GOLDBEES.NS"), any());
		// silver's day of entry could not be read: nothing is stored, so the entered price stands
		verify(investments, never()).saveInstrumentPricesWithFx(any(), eq("inst-refused"), any(), anyList(), anyList(), anyList());
	}

	@Test
	void otherMarketPricesAreSkippedWithNoEnabledYahooConnectionAndNeverFailThePriceHistoryFetch() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		stocksHeld(List.of(), List.of());
		when(investments.findManualPriceInstruments()).thenReturn(List.of(manualInstrument("inst-nvda", "NVDA", "Nvidia", "us_equity", "USD")));

		assertEquals("0 stocks: 0 daily closes stored", history.priceHistoryStart().getNote());
		verify(yahoo, never()).dailyCloses(any(), any(), any(), any());
		verify(investments, never()).saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList());

		// a refusal by Yahoo, and even a database error, are only logged: the fetch still ends as it would have
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		when(yahoo.dailyCloses(any(), any(), any(), any())).thenThrow(new IllegalStateException("Yahoo refused the request (HTTP 429)"));
		assertEquals("0 stocks: 0 daily closes stored", history.priceHistoryStart().getNote());
		when(investments.findManualPriceInstruments()).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("down"));
		assertEquals("0 stocks: 0 daily closes stored", history.priceHistoryStart().getNote());
		verify(investments, never()).saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList());
	}

	@Test
	void otherMarketPricesAreStillRefreshedWhenTheBrokerSignInFails() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		org.mockito.Mockito.doThrow(new IllegalStateException("Invalid totp")).when(angel).login(any(), any());
		when(investments.findManualPriceInstruments()).thenReturn(List.of(manualInstrument("inst-nvda", "NVDA", "Nvidia", "us_equity", "USD")));
		when(yahoo.dailyCloses(any(), eq("NVDA"), any(), any())).thenReturn(List.of(candle("2026-11-27", "150")));
		when(yahoo.dailyCloses(any(), eq("INR=X"), any(), any())).thenReturn(List.of(candle("2026-11-27", "84.5")));

		assertTrue(history.priceHistoryStart().getNote().startsWith("Failed"), "the broker part failed");
		verify(investments).saveInstrumentPricesWithFx(any(), eq("inst-nvda"), eq("yahoo"), anyList(), anyList(), anyList());
	}

	// The BFF's once-a-minute tick: these prices need no broker, no market window and no broker job switch, only an enabled Yahoo connection.
	@Test
	void otherMarketPricesRunOnceADayFromSevenOnEveryDayOfTheWeekWithoutTheBroker() {
		jobs.set(job(false, 10, List.of(1, 5, 10, 15, 30, 60), 3, 30));
		when(investments.findManualPriceInstruments()).thenReturn(List.of(manualInstrument("inst-nvda", "NVDA", "Nvidia", "us_equity", "USD")));
		when(yahoo.dailyCloses(any(), eq("NVDA"), any(), any())).thenReturn(List.of(candle("2026-12-04", "150")));
		when(yahoo.dailyCloses(any(), eq("INR=X"), any(), any())).thenReturn(List.of(candle("2026-12-04", "84.5")));

		moving.set("2026-12-05T07:00:00");
		when(connections.findAll()).thenReturn(List.of());
		assertEquals(0, service.syncDue(SERVICE_KEY), "a Saturday, no Yahoo connection: nothing is asked and the day's lock is not taken");
		verify(nexusCache, never()).tryLock(any(), any(java.time.Duration.class));

		when(connections.findAll()).thenReturn(List.of(yahooRow(true)));
		moving.set("2026-12-05T06:50:00");
		service.syncDue(SERVICE_KEY);
		moving.set("2026-12-05T07:05:00");
		service.syncDue(SERVICE_KEY);
		verify(investments, never()).saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList());

		moving.set("2026-12-05T07:10:00");
		assertEquals(0, service.syncDue(SERVICE_KEY), "not counted as a broker fetch");
		verify(nexusCache).tryLock(eq("wealth:other-prices:2026-12-05"), any(java.time.Duration.class));
		verify(investments).saveInstrumentPricesWithFx(eq(WealthServiceConstants.ACTOR_CRON), eq("inst-nvda"), eq("yahoo"), anyList(), anyList(), anyList());

		moving.set("2026-12-05T07:20:00");
		service.syncDue(SERVICE_KEY);
		moving.set("2026-12-05T19:00:00");
		service.syncDue(SERVICE_KEY);
		verify(investments, org.mockito.Mockito.times(1)).saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList());

		moving.set("2026-12-06T07:00:00");
		service.syncDue(SERVICE_KEY);
		verify(investments, org.mockito.Mockito.times(2)).saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList());

		// another instance already has the next day's lock: this one stays out
		when(nexusCache.tryLock(eq("wealth:other-prices:2026-12-07"), any(java.time.Duration.class))).thenReturn(false);
		moving.set("2026-12-07T07:00:00");
		service.syncDue(SERVICE_KEY);
		verify(investments, org.mockito.Mockito.times(2)).saveInstrumentPricesWithFx(any(), any(), any(), anyList(), anyList(), anyList());
	}

	// A throttled Angel One stays shut for hours: with Yahoo to turn to, the waits are skipped, so a whole refused run takes seconds instead of half an hour.
	@Test
	void withAYahooConnectionARefusedStockIsNotWaitedOutAndOneAngelOneHasNoTokenForIsStillPriced() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		BrokerSyncServiceImple history = historyService("2026-11-30T16:00:00");
		history.userSave(login("k", "A1", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doReturn("jwt").when(angel).login(any(), any());
		stocksHeld(List.of(instrument("inst-hal", "HAL"), instrument("inst-new", "NEWCO")), List.of(holding("HAL-EQ", "NSE", "5", "1", "1")));
		org.mockito.Mockito.doThrow(new IllegalStateException("Access denied because of exceeding access rate")).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		org.mockito.Mockito.doReturn(null).when(angel).shareToken(any(), any(), any(), any(), eq("NEWCO"));
		when(yahoo.dailyCloses(any(), eq("HAL.NS"), any(), any())).thenReturn(List.of(candle("2026-11-27", "101")));
		when(yahoo.dailyCloses(any(), eq("NEWCO.NS"), any(), any())).thenReturn(List.of(candle("2026-11-27", "55")));
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(1);

		var result = history.priceHistoryStart();

		assertEquals(2, result.getFetched());
		assertEquals(0, result.getFailed());
		verify(angel, org.mockito.Mockito.times(1)).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		verify(investments).saveInstrumentPrices(any(), eq("inst-new"), eq("angel-one-eod"), anyList(), anyList());
	}

	@Test
	void aRateLimitIsTriedAgainAfterEachPauseAndGivesUpAfterTheLast() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		stocksHeld(List.of(instrument("inst-hal", "HAL")), List.of(holding("HAL-EQ", "NSE", "5", "1", "1")));
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(1);
		org.mockito.Mockito.doThrow(new IllegalStateException("Access denied because of exceeding access rate")).doThrow(new IllegalStateException("Angel One asked to slow down (HTTP 403)"))
				.doReturn(List.of(candle("2026-11-27", "101"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		assertEquals(1, history.priceHistoryStart().getFetched());
		verify(angel, org.mockito.Mockito.times(3)).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		org.mockito.Mockito.clearInvocations(angel);
		org.mockito.Mockito.doThrow(new IllegalStateException("exceeding access rate")).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		assertEquals(1, history.priceHistoryStart().getFailed());
		verify(angel, org.mockito.Mockito.times(4)).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		org.mockito.Mockito.clearInvocations(angel);
		org.mockito.Mockito.doThrow(new IllegalStateException("Invalid Token")).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		assertEquals(1, history.priceHistoryStart().getFailed());
		verify(angel, org.mockito.Mockito.times(1)).dailyCloses(any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void aPriceHistoryFetchIsForAnAdminNeedsTheProviderACompleteLoginAndAWorkingSignIn() {
		when(connections.findAll()).thenReturn(List.of());
		BrokerSyncServiceImple history = historyService("2026-11-30T16:00:00");
		assertEquals(BaseError.PROVIDER_NOT_FOUND, codeOf(history::priceHistoryStart));

		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		history.userSave(login("k", "A1", "", "", "", false));
		assertEquals(BaseError.CREDENTIALS_INCOMPLETE, codeOf(history::priceHistoryStart));

		history.userSave(login("", "", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doThrow(new IllegalStateException("Invalid totp")).when(angel).login(any(), any());
		var failed = history.priceHistoryStart();
		assertFalse(failed.isRunning());
		assertEquals("Failed: Invalid totp", failed.getNote(), "a sign-in that fails is the end result, not an exception");
		assertEquals("Failed: Invalid totp", history.priceHistoryStatus().getNote());
		verify(angel, never()).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		org.mockito.Mockito.doThrow(new KarthiException(BaseError.PROVIDER_INVALID)).when(context).requireAdmin();
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(history::priceHistoryStart));
		assertEquals(BaseError.PROVIDER_INVALID, codeOf(history::priceHistoryStatus));
		verify(investments, never()).saveInstrumentPrices(any(), any(), any(), anyList(), anyList());
	}

	@Test
	void theDailyEvidenceJobStartsThePriceHistoryAsTheOwnerWithoutTheAdminCheckAndReadsItsProgress() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		BrokerSyncServiceImple history = historyService("2026-11-30T16:00:00");
		history.userSave(login("k", "A1", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doThrow(new IllegalStateException("Invalid totp")).when(angel).login(any(), any());
		org.mockito.Mockito.doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();

		assertEquals("Failed: Invalid totp", history.priceHistoryStartAs(OWNER).getNote(), "the job needs no signed-in admin; it signs in with the owner's saved login");
		assertEquals("Failed: Invalid totp", history.priceHistoryProgress().getNote());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(history::priceHistoryStart), "the button still needs an admin");

		when(connections.findAll()).thenReturn(List.of());
		assertEquals(BaseError.PROVIDER_NOT_FOUND, codeOf(() -> history.priceHistoryStartAs(OWNER)));
	}

	@Test
	void aSecondPressWhileTheFirstIsRunningOnlyShowsItsProgressAndALaterPressStartsAgain() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		stocksHeld(List.of(instrument("inst-hal", "HAL"), instrument("inst-bel", "BEL")), List.of(holding("HAL-EQ", "NSE", "5", "1", "1"), holding("BEL-EQ", "NSE", "3", "1", "1")));
		java.util.List<String> seen = new java.util.ArrayList<>();
		org.mockito.Mockito.doAnswer(i -> {
			var progress = history.priceHistoryStart();
			seen.add(progress.isRunning() + ":" + progress.getProcessed() + "/" + progress.getStocks());
			if (seen.size() <= 2) {
				assertEquals(seen.size() - 1, history.priceHistoryStatus().getProcessed(), "the status shows how many stocks are done");
			}
			return List.of(candle("2026-11-27", "101"));
		}).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(1);

		var result = history.priceHistoryStart();

		assertEquals(List.of("true:0/2", "true:1/2"), seen.subList(0, 2), "a press while it runs starts nothing new and shows the progress");
		assertFalse(result.isRunning());
		assertEquals(2, result.getProcessed());
		assertEquals(2, result.getFetched());
		verify(angel, org.mockito.Mockito.times(1)).login(any(), any());
		assertEquals(2, history.priceHistoryStart().getFetched(), "a press after it finished starts a new fetch");
		verify(angel, org.mockito.Mockito.times(2)).login(any(), any());
	}

	@Test
	void theHistoryStatusIsIdleWithTheStoredDaysBeforeAnyFetch() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		when(investments.findPriceHistoryAll("angel-one-eod")).thenReturn(List.of(summaryRow(120, "2026-11-26T10:00:00Z"), summaryRow(285, "2026-11-27T10:00:00Z")));

		var idle = history.priceHistoryStatus();

		assertFalse(idle.isRunning());
		assertEquals(285, idle.getDays(), "the most days any stock has");
		assertEquals(java.sql.Timestamp.from(java.time.Instant.parse("2026-11-27T10:00:00Z")), idle.getLast());
		assertEquals(0, idle.getStocks());
	}

	// ---- only the missing days ----

	private void oneStockHeld(String instrumentId) {
		stocksHeld(List.of(instrument(instrumentId, "HAL")), List.of(holding("HAL-EQ", "NSE", "5", "1", "1")));
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenAnswer(i -> ((List<?>) i.getArgument(3)).size());
	}

	@Test
	void aStockWithEnoughDaysStoredOnlyAsksForTheDaysAfterItsNewestClose() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(285, "2026-11-27"));
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-30", "102"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		var result = history.priceHistoryStart();

		verify(angel).dailyCloses(any(), any(), any(), eq("NSE"), eq("1"), eq(java.time.LocalDate.of(2026, 11, 28)), eq(java.time.LocalDate.of(2026, 11, 30)));
		assertEquals(1, result.getFetched());
		assertEquals(1, result.getStored());
		assertEquals(0, result.getSkipped());
		assertEquals("1 stock: 1 daily closes stored", result.getNote());
	}

	@Test
	void aStockThatIsUpToDateIsSkippedWithNoCallToAngelOne() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(285, "2026-11-30"));

		var result = history.priceHistoryStart();

		verify(angel, never()).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		verify(angel, never()).shareToken(any(), any(), any(), any(), any());
		verify(investments, never()).saveInstrumentPrices(any(), any(), any(), anyList(), anyList());
		assertEquals(1, result.getSkipped());
		assertEquals(0, result.getFetched());
		assertEquals(0, result.getFailed());
		assertEquals("1 stock: 0 daily closes stored, 1 already up to date", result.getNote());
	}

	@Test
	void onAWeekendOrWhileTheMarketIsOpenTheLastTradingDaysCloseIsAllThatIsExpected() {
		// Saturday: Friday's close is the newest there is
		BrokerSyncServiceImple saturday = readyForHistory("2026-11-28T12:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(285, "2026-11-27"));
		assertEquals(1, saturday.priceHistoryStart().getSkipped());

		// Monday at noon: the market is open, so Friday's close is still the newest
		BrokerSyncServiceImple mondayNoon = historyService("2026-11-30T12:00:00");
		assertEquals(1, mondayNoon.priceHistoryStart().getSkipped());

		// Monday after the close: Monday's close is missing
		BrokerSyncServiceImple mondayEvening = historyService("2026-11-30T16:00:00");
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-30", "102"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		assertEquals(1, mondayEvening.priceHistoryStart().getFetched());
		verify(angel, org.mockito.Mockito.times(1)).dailyCloses(any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void aStockWithTooFewDaysStoredIsFetchedInFullAgain() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(50, "2026-11-27"));
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-26", "100"), candle("2026-11-27", "101"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		history.priceHistoryStart();

		verify(angel).dailyCloses(any(), any(), any(), any(), any(), eq(java.time.LocalDate.of(2026, 11, 30).minusDays(1825)), eq(java.time.LocalDate.of(2026, 11, 30)));
	}

	@Test
	void aChosenFromDateIsTheFirstDayAskedFor() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(50, "2026-11-27"));
		org.mockito.Mockito.doReturn(List.of(candle("2026-06-02", "100"), candle("2026-11-27", "101"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		history.priceHistoryStart("2026-06-01");

		verify(angel).dailyCloses(any(), any(), any(), any(), any(), eq(java.time.LocalDate.of(2026, 6, 1)), eq(java.time.LocalDate.of(2026, 11, 30)));
	}

	@Test
	void aFromDateThatIsNotADateIsInTheFutureOrOlderThanTheLimitIsRefusedBeforeAnythingStarts() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");

		assertEquals(BaseError.HISTORY_FROM_INVALID, codeOf(() -> history.priceHistoryStart("01/06/2026")));
		assertEquals(BaseError.HISTORY_FROM_INVALID, codeOf(() -> history.priceHistoryStart("2026-13-45")));
		assertEquals(BaseError.HISTORY_FROM_INVALID, codeOf(() -> history.priceHistoryStart("2026-11-30")), "today is not a past day yet");
		assertEquals(BaseError.HISTORY_FROM_INVALID, codeOf(() -> history.priceHistoryStart("2027-01-01")));
		assertEquals(BaseError.HISTORY_FROM_INVALID, codeOf(() -> history.priceHistoryStart("2020-01-01")));
		verify(angel, never()).dailyCloses(any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void aTopUpThatGetsNothingNewIsNotAFailureButAFirstFetchThatGetsNothingIs() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		org.mockito.Mockito.doReturn(List.of()).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(285, "2026-11-26"));
		var topUp = history.priceHistoryStart();
		assertEquals(0, topUp.getFailed(), "a holiday has no new close");
		assertEquals(1, topUp.getFetched());

		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(null);
		assertEquals(1, history.priceHistoryStart().getFailed(), "a stock that never had any history and gets none is reported");
	}

	private static com.wealth.bss.common.model.entity.WealthPriceHistorySummaryEntity storedFrom(int days, String firstIstDay, String lastIstDay) {
		com.wealth.bss.common.model.entity.WealthPriceHistorySummaryEntity have = stored(days, lastIstDay);
		have.setFirstAsOf(java.sql.Timestamp.from(java.time.ZonedDateTime.parse(firstIstDay + "T15:30:00+05:30[Asia/Kolkata]").toInstant()));
		return have;
	}

	@Test
	void aStockUpToDateWhoseHistoryStartsLateIsAskedForItsOlderDaysAndOnlyUntilNoneComeBack() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(storedFrom(285, "2025-10-07", "2026-11-30"));
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(2);
		org.mockito.Mockito.doReturn(List.of(candle("2025-10-03", "98"), candle("2025-10-06", "99"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		var first = history.priceHistoryStart();

		assertEquals(1, first.getFetched(), "up to date, but the older days were fetched");
		assertEquals(2, first.getStored());
		verify(angel).dailyCloses(any(), any(), any(), any(), any(), eq(java.time.LocalDate.of(2026, 11, 30).minusDays(1825)), eq(java.time.LocalDate.of(2025, 10, 6)));

		org.mockito.Mockito.doReturn(List.of()).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		history.priceHistoryStart();
		var third = history.priceHistoryStart();

		assertEquals(1, third.getSkipped(), "a stock that gave no older days is not asked again");
		verify(angel, org.mockito.Mockito.times(2)).dailyCloses(any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void aStockWhoseHistoryAlreadyReachesBackToTheWindowIsNotAskedForOlderDays() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(storedFrom(1250, "2021-12-03", "2026-11-30"));

		var result = history.priceHistoryStart();

		assertEquals(1, result.getSkipped());
		verify(angel, org.mockito.Mockito.never()).dailyCloses(any(), any(), any(), any(), any(), any(), any());
	}

	// ---- the timed fetch through Kafka: the tick hands each user over; Redis claim and wait ----

	private com.wealth.bss.nexus.service.IfNexusEventService kafkaEvents(boolean accepts) throws Exception {
		com.wealth.bss.nexus.service.IfNexusEventService kafka = mock(com.wealth.bss.nexus.service.IfNexusEventService.class);
		when(kafka.publishBrokerSync(any(), any())).thenReturn(accepts);
		java.lang.reflect.Field field = BrokerSyncServiceImple.class.getDeclaredField("events");
		field.setAccessible(true);
		field.set(service, kafka);
		return kafka;
	}

	@Test
	void theTickHandsAUserToKafkaInsteadOfWaitingForTheBroker() throws Exception {
		oneUserWithAutoFetch(1);
		com.wealth.bss.nexus.service.IfNexusEventService kafka = kafkaEvents(true);

		assertEquals(1, service.syncDue(SERVICE_KEY));

		verify(kafka).publishBrokerSync(OWNER, OWNER);
		verify(angel, org.mockito.Mockito.never()).portfolio(any(), any());
	}

	@Test
	void whenKafkaDoesNotTakeItTheTickFetchesTheUserItselfAndFreesTheClaim() throws Exception {
		oneUserWithAutoFetch(1);
		brokerShows("100");
		kafkaEvents(false);

		assertEquals(1, service.syncDue(SERVICE_KEY));

		verify(angel).portfolio(any(), any());
		verify(nexusCache).remove(WealthServiceConstants.BROKER_USER_CLAIM + OWNER);
	}

	@Test
	void aFetchThatCameBackFromKafkaRunsOnAWorkerAndFreesTheClaim() throws Exception {
		oneUserWithAutoFetch(1);
		brokerShows("100");
		com.wealth.bss.nexus.service.IfNexusEventService kafka = kafkaEvents(true);
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null)));
		service.listen();
		org.mockito.ArgumentCaptor<java.util.function.Consumer<String>> handler = org.mockito.ArgumentCaptor.forClass(java.util.function.Consumer.class);
		verify(kafka).onBrokerSync(handler.capture());

		handler.getValue().accept(OWNER);

		verify(angel, org.mockito.Mockito.timeout(5000)).portfolio(any(), any());
		verify(nexusCache, org.mockito.Mockito.timeout(5000)).remove(WealthServiceConstants.BROKER_USER_CLAIM + OWNER);
	}

	@Test
	void aUserWhoIsWaitingAfterFailuresIsNotFetchedOrSent() throws Exception {
		oneUserWithAutoFetch(1);
		com.wealth.bss.nexus.service.IfNexusEventService kafka = kafkaEvents(true);
		when(nexusCache.get(WealthServiceConstants.BROKER_USER_FAILS + OWNER + ":wait")).thenReturn("1");

		assertEquals(0, service.syncDue(SERVICE_KEY));

		verify(kafka, org.mockito.Mockito.never()).publishBrokerSync(any(), any());
		verify(angel, org.mockito.Mockito.never()).portfolio(any(), any());
	}

	@Test
	void aFailedFetchStartsAWaitAndASuccessfulOneClearsIt() {
		oneUserWithAutoFetch(1);
		org.mockito.Mockito.doThrow(new IllegalStateException("Angel One could not be reached")).when(angel).portfolio(any(), any());
		service.syncDue(SERVICE_KEY);
		verify(nexusCache).put(eq(WealthServiceConstants.BROKER_USER_FAILS + OWNER + ":wait"), eq("1"), any());

		org.mockito.Mockito.reset(angel);
		brokerShows("100");
		moving.plusMinutes(2);
		service.syncDue(SERVICE_KEY);
		verify(nexusCache).remove(WealthServiceConstants.BROKER_USER_FAILS + OWNER + ":wait");
	}

	private static List<com.wealth.bss.common.model.entity.WealthDailyCloseEntity> closesUpTo(String lastDay, String... prices) {
		List<com.wealth.bss.common.model.entity.WealthDailyCloseEntity> rows = new java.util.ArrayList<>();
		java.time.LocalDate last = java.time.LocalDate.parse(lastDay);
		for (int i = 0; i < prices.length; i++) {
			com.wealth.bss.common.model.entity.WealthDailyCloseEntity row = new com.wealth.bss.common.model.entity.WealthDailyCloseEntity();
			row.setAsOf(java.sql.Timestamp.from(last.minusDays(prices.length - 1L - i).atTime(15, 30).atZone(java.time.ZoneId.of("Asia/Kolkata")).toInstant()));
			row.setPrice(new BigDecimal(prices[i]));
			rows.add(row);
		}
		return rows;
	}

	// Bosch, December 2026: Angel One divides its whole history by 20 on the ex-date; only the new days were added to the old prices.
	@Test
	void whenTheSourceRepricedItsHistoryAfterASplitAllOfItIsReadAgainAndReplaced() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(285, "2026-11-27"));
		when(investments.findDailyCloses("inst-hal", "angel-one-eod")).thenReturn(closesUpTo("2026-11-27", "56000", "56500", "56900"));
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-26", "2825"), candle("2026-11-27", "2845"), candle("2026-11-30", "2900"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());
		when(investments.replaceInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(3);

		assertEquals(1, history.priceHistoryStart().getFetched());

		verify(investments, never()).saveInstrumentPrices(any(), any(), any(), anyList(), anyList());
		ArgumentCaptor<List<BigDecimal>> prices = ArgumentCaptor.forClass(List.class);
		verify(investments).replaceInstrumentPrices(any(), eq("inst-hal"), eq("angel-one-eod"), anyList(), prices.capture());
		assertEquals(List.of(new BigDecimal("2825"), new BigDecimal("2845"), new BigDecimal("2900")), prices.getValue());
		verify(angel).dailyCloses(any(), any(), any(), any(), any(), eq(java.time.LocalDate.of(2026, 11, 30).minusDays(1825)), eq(java.time.LocalDate.of(2026, 11, 30)));
	}

	@Test
	void anOrdinaryTopUpOnlyAddsTheNewDays() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(285, "2026-11-27"));
		when(investments.findDailyCloses("inst-hal", "angel-one-eod")).thenReturn(closesUpTo("2026-11-27", "100", "101", "102"));
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-27", "102"), candle("2026-11-30", "103"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		history.priceHistoryStart();

		ArgumentCaptor<List<BigDecimal>> prices = ArgumentCaptor.forClass(List.class);
		verify(investments).saveInstrumentPrices(any(), any(), any(), anyList(), prices.capture());
		assertEquals(List.of(new BigDecimal("103")), prices.getValue());
		verify(investments, never()).replaceInstrumentPrices(any(), any(), any(), anyList(), anyList());
	}

	@Test
	void aHistoryAlreadyMixedIsHealedEvenWhenItIsUpToDateAndOnlyLookedIntoOnce() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(285, "2026-11-30"));
		when(investments.findDailyCloses("inst-hal", "angel-one-eod")).thenReturn(closesUpTo("2026-11-30", "56900", "2845", "2900"));
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-28", "2845"), candle("2026-11-29", "2845"), candle("2026-11-30", "2900"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		history.priceHistoryStart();
		history.priceHistoryStart();

		verify(investments, org.mockito.Mockito.times(1)).replaceInstrumentPrices(any(), any(), any(), anyList(), anyList());
	}

	@Test
	void aRepricedHistoryThatCannotBeReadInFullWritesNothingSoOldAndNewPricesAreNeverMixed() {
		BrokerSyncServiceImple history = readyForHistory("2026-11-30T16:00:00");
		oneStockHeld("inst-hal");
		when(investments.findPriceHistoryByInstrument("inst-hal", "angel-one-eod")).thenReturn(stored(285, "2026-11-27"));
		when(investments.findDailyCloses("inst-hal", "angel-one-eod")).thenReturn(closesUpTo("2026-11-27", "56000", "56100", "56200", "56300", "56400", "56900"));
		org.mockito.Mockito.doReturn(List.of(candle("2026-11-27", "2845"), candle("2026-11-30", "2900"))).when(angel).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		assertEquals(1, history.priceHistoryStart().getFailed());

		verify(investments, never()).saveInstrumentPrices(any(), any(), any(), anyList(), anyList());
		verify(investments, never()).replaceInstrumentPrices(any(), any(), any(), anyList(), anyList());
	}

	@Test
	void whenAngelOneAsksToSlowDownAtTheSignInThePricesComeFromYahooAloneAndOtherRefusalsStillFail() {
		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		BrokerSyncServiceImple history = historyService("2026-11-30T16:00:00");
		history.userSave(login("k", "A1", "1234", "JBSWY3DP", "00:11", false));
		org.mockito.Mockito.doThrow(new IllegalStateException("Angel One asked to slow down (kept quiet for 27 s more)")).when(angel).login(any(), any());
		when(investments.findHeldInstruments()).thenReturn(List.of(instrument("inst-hal", "HAL")));
		when(yahoo.dailyCloses(any(), eq("HAL.NS"), any(), any())).thenReturn(List.of(candle("2026-11-27", "101")));
		when(investments.saveInstrumentPrices(any(), any(), any(), anyList(), anyList())).thenReturn(1);

		var result = history.priceHistoryStart();

		assertEquals(1, result.getStored());
		assertEquals("1 stock: 1 daily closes stored", result.getNote());
		verify(angel, never()).dailyCloses(any(), any(), any(), any(), any(), any(), any());

		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(false)));
		assertTrue(history.priceHistoryStart().getNote().startsWith("Failed"), "without Yahoo there is nowhere else to ask");

		when(connections.findAll()).thenReturn(List.of(angelRow(false, true, false, null), yahooRow(true)));
		org.mockito.Mockito.doThrow(new IllegalStateException("Invalid totp")).when(angel).login(any(), any());
		assertTrue(history.priceHistoryStart().getNote().startsWith("Failed"), "wrong sign-in details are still said");
	}
}

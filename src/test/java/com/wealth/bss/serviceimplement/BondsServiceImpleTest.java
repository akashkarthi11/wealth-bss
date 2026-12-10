package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.wealth.bss.common.model.dao.IfWealthBondDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.entity.WealthBondHoldingEntity;
import com.wealth.bss.common.model.entity.WealthBondPayoutEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.ExaClient;
import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.serviceinterface.IfInvestmentsService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.invest.BondDto;
import com.wealth.common.model.dto.invest.BondLookupDto;
import com.wealth.common.model.dto.invest.BondLookupRequestDto;
import com.wealth.common.model.dto.invest.BondPartDto;
import com.wealth.common.model.dto.invest.BondPayoutDto;
import com.wealth.common.model.dto.invest.BondSaveRequestDto;
import com.wealth.common.model.dto.invest.BondTermsDto;
import com.wealth.common.model.dto.invest.HoldingDto;
import com.wealth.common.model.dto.invest.HoldingSaveRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class BondsServiceImpleTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String ACCOUNT = "ade107d7-e1fa-43dd-8645-fc2b9414a48f";
	private static final String INSTRUMENT = "385c624d-6726-4a21-a264-972756ed5a93";
	private static final String ISIN = "INE00XL07015";

	private IfWealthBondDao dao;
	private IfInvestmentsService investments;
	private IfRequestContextService context;
	private IfWealthConnectionDao connections;
	private SettingsCipher cipher;
	private ExaClient exa;
	private BondsServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthBondDao.class);
		investments = mock(IfInvestmentsService.class);
		context = mock(IfRequestContextService.class);
		connections = mock(IfWealthConnectionDao.class);
		cipher = mock(SettingsCipher.class);
		exa = mock(ExaClient.class);
		service = new BondsServiceImple(dao, investments, context, connections, cipher, exa);
		RequestHeaderUtil.setUserId(USER);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static BondLookupRequestDto asking(String query) {
		BondLookupRequestDto request = new BondLookupRequestDto();
		request.setQuery(query);
		return request;
	}

	private void exaIsConnected() {
		WealthConnectionEntity row = new WealthConnectionEntity();
		row.setProvider("exa");
		row.setEnabled(true);
		row.setBaseUrl("https://api.exa.ai");
		row.setCredentialEnc("encrypted");
		when(connections.findAll()).thenReturn(List.of(row));
		when(cipher.decrypt("encrypted")).thenReturn("the-key");
	}

	// The owner's bond as the form sends it: one bond bought on 1 Dec 2026, 9.75% on 10,000 paid every quarter to 27 Nov 2028.
	private static BondSaveRequestDto bond(boolean previewOnly) {
		HoldingSaveRequestDto holding = new HoldingSaveRequestDto();
		holding.setAccountId(ACCOUNT);
		holding.setAssetClass("bond");
		holding.setName("B.N. Agritech Limited");
		holding.setSymbol("BN-AGRITECH-LTD");
		holding.setUnit("unit");
		holding.setQuantity(BigDecimal.ONE);
		holding.setInvestedValue(new BigDecimal("9700.01"));
		holding.setPrice(new BigDecimal("9700.01"));
		BondTermsDto terms = new BondTermsDto();
		terms.setIsin(" ine00xl07015 ");
		terms.setFaceValue(new BigDecimal("10000"));
		terms.setCouponPercent(new BigDecimal("9.75"));
		terms.setPayoutFrequency("quarterly");
		terms.setMaturityDate("2028-11-27");
		terms.setSecured(Boolean.TRUE);
		terms.setSourceUrls(new ArrayList<>(List.of("https://one.example/bond", "javascript:alert(1)", " https://two.example/bond ")));
		BondSaveRequestDto request = new BondSaveRequestDto();
		request.setHolding(holding);
		request.setBoughtOn("2026-12-01");
		request.setTerms(terms);
		request.setPreviewOnly(previewOnly);
		return request;
	}

	@Test
	void aLookupWithoutAnExaKeySaysSoAndSearchesNothing() {
		when(connections.findAll()).thenReturn(List.of());

		BondLookupDto result = service.lookup(asking(ISIN));

		assertFalse(result.isFound());
		assertEquals("Exa is not set up: add its key in Settings > Connections. Type the terms by hand.", result.getNote());
		verifyNoInteractions(exa);
	}

	@Test
	void aLookupAsksExaWithTheSavedKeyAndReturnsWhatThePagesAgreeOn() throws Exception {
		exaIsConnected();
		ArrayNode pages = (ArrayNode) new ObjectMapper().readTree("[{\"title\":\"One\",\"url\":\"https://one.example\",\"summary\":\"{\\\"isin\\\":\\\"INE00XL07015\\\",\\\"faceValue\\\":10000,"
				+ "\\\"couponPercent\\\":9.75,\\\"payoutFrequency\\\":\\\"quarterly\\\",\\\"maturityDate\\\":\\\"2028-11-27\\\"}\"},"
				+ "{\"title\":\"Two\",\"url\":\"https://two.example\",\"summary\":\"{\\\"couponPercent\\\":9.75,\\\"maturityDate\\\":\\\"2028-11-27\\\"}\"}]");
		when(exa.search(eq("https://api.exa.ai"), eq("the-key"), any(), anyInt(), any(), any())).thenReturn(pages);

		BondLookupDto result = service.lookup(asking(" ine00xl07015 "));

		ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
		verify(exa).search(eq("https://api.exa.ai"), eq("the-key"), query.capture(), eq(6), any(), any());
		assertTrue(query.getValue().startsWith(ISIN + " "));
		assertTrue(result.isFound());
		assertNull(result.getNote());
		assertEquals(ISIN, result.getTerms().getIsin());
		assertEquals("2028-11-27", result.getTerms().getMaturityDate());
		assertEquals(List.of("Face value", "Interest paid"), result.getUnconfirmed());
		assertEquals(2, result.getSources().size());
	}

	@Test
	void aLookupThatExaRefusesOrThatFindsNothingReturnsANoteNotAnError() {
		exaIsConnected();
		when(exa.search(any(), any(), any(), anyInt(), any(), any())).thenThrow(new IllegalStateException("Exa has no search credit left on this key, or the key is missing"));
		assertEquals("Exa has no search credit left on this key, or the key is missing. Type the terms by hand.", service.lookup(asking("B.N. Agritech")).getNote());

		ExaClient empty = mock(ExaClient.class);
		when(empty.search(any(), any(), any(), anyInt(), any(), any())).thenReturn(new ObjectMapper().createArrayNode());
		BondLookupDto nothing = new BondsServiceImple(dao, investments, context, connections, cipher, empty).lookup(asking("B.N. Agritech"));
		assertFalse(nothing.isFound());
		assertEquals("No page stated the terms of this bond. Type the terms by hand.", nothing.getNote());
	}

	@Test
	void aQueryMustBeThreeToEightyCharactersAndANonAdminMayLookUpAndSave() {
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.lookup(asking("ab"))).getMessage());
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.lookup(asking("x".repeat(81)))).getMessage());
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();
		when(connections.findAll()).thenReturn(List.of());
		assertFalse(service.lookup(asking(ISIN)).isFound());
		assertEquals(List.of(), service.save(bond(true)).getProblems());
		org.mockito.Mockito.verify(context, org.mockito.Mockito.never()).requireAdmin();
	}

	@Test
	void aPreviewWorksOutThePayoutCalendarAndSavesNothing() {
		BondDto result = service.save(bond(true));

		assertEquals(List.of(), result.getProblems());
		assertFalse(result.isSaved());
		assertEquals(9, result.getPayouts().size());
		assertEquals("2027-02-27", result.getPayouts().get(0).getDueOn());
		assertEquals(new BigDecimal("245.75"), result.getPayouts().get(0).getExpectedAmount());
		assertEquals("principal", result.getPayouts().get(8).getKind());
		assertEquals(new BigDecimal("10000.00"), result.getPayouts().get(8).getExpectedAmount());
		assertEquals(ISIN, result.getTerms().getIsin());
		assertEquals("fixed", result.getTerms().getCouponType());
		assertEquals("actual_actual", result.getTerms().getDayCount());
		assertEquals("at_maturity", result.getTerms().getRepayment());
		assertEquals("B.N. Agritech Limited", result.getTerms().getIssuer());
		assertEquals(List.of("https://one.example/bond", "https://two.example/bond"), result.getTerms().getSourceUrls());
		verifyNoInteractions(investments, dao);
	}

	private static BondPartDto part(String dueOn, String percent) {
		BondPartDto part = new BondPartDto();
		part.setDueOn(dueOn);
		part.setPercent(new BigDecimal(percent));
		return part;
	}

	@Test
	void aBondRepaidInPartsGetsEachPartAndInterestOnWhatIsStillOwed() {
		BondSaveRequestDto request = bond(true);
		request.getTerms().setPayoutFrequency("yearly");
		request.getTerms().setRepayment("in_parts");
		request.getTerms().setParts(new ArrayList<>(List.of(part("2028-11-27", "40"), part("2027-11-27", "60"))));

		BondDto result = service.save(request);

		assertEquals(List.of(), result.getProblems());
		assertEquals(List.of("2027-11-27 60", "2028-11-27 40"), result.getTerms().getParts().stream().map(row -> row.getDueOn() + " " + row.getPercent().toPlainString()).toList());
		assertEquals(List.of("interest", "principal", "interest", "principal"), result.getPayouts().stream().map(BondPayoutDto::getKind).toList());
		assertEquals(new BigDecimal("6000.00"), result.getPayouts().get(1).getExpectedAmount());
		assertEquals(new BigDecimal("4000.00"), result.getPayouts().get(3).getExpectedAmount());
		assertEquals(new BigDecimal("390.00"), result.getPayouts().get(2).getExpectedAmount());
	}

	@Test
	void aPayoutDayMovesTheInterestDatesAndMustBeADayOfTheMonthWithInterestPaidBeforeMaturity() {
		BondSaveRequestDto request = bond(true);
		request.getTerms().setPayoutDay(1);
		BondDto result = service.save(request);
		assertEquals(List.of(), result.getProblems());
		assertEquals("2027-03-01", result.getPayouts().get(0).getDueOn());
		assertEquals(Integer.valueOf(1), result.getTerms().getPayoutDay());

		request.getTerms().setPayoutDay(32);
		assertEquals(List.of("The payout day is a day of the month, 1 to 31."), service.save(request).getProblems());

		request.getTerms().setPayoutDay(1);
		request.getTerms().setPayoutFrequency("on_maturity");
		assertEquals(List.of("A payout day goes with interest paid every month or longer, not at maturity."), service.save(request).getProblems());
	}

	@Test
	void repaymentPartsThatDoNotAddUpOrFallOutsideTheBondsLifeComeBackAsProblems() {
		BondSaveRequestDto request = bond(true);
		request.getTerms().setRepayment("in_parts");
		request.getTerms().setParts(new ArrayList<>(List.of(part("2027-11-27", "60"), part("2028-11-27", "30"))));
		assertEquals(List.of("The repayment parts add up to 90%; they must make 100%."), service.save(request).getProblems());

		request.getTerms().setParts(new ArrayList<>(List.of(part("2027-11-27", "60"), part("2029-01-01", "40"))));
		assertEquals(List.of("A repayment part on 2029-01-01 falls outside the life of the bond."), service.save(request).getProblems());

		request.getTerms().setParts(new ArrayList<>(List.of(part("2027-11-27", "60"), part("2027-11-27", "40"))));
		assertEquals(List.of("Two repayment parts fall on 2027-11-27."), service.save(request).getProblems());

		request.getTerms().setParts(new ArrayList<>(List.of(part("2027-11-27", "0"), part("2028-11-27", "100"))));
		assertEquals(List.of("Each repayment part needs a date and a percent above 0 and up to 100."), service.save(request).getProblems());

		request.getTerms().setRepayment("at_maturity");
		assertEquals(List.of(), service.save(request).getProblems());
		assertEquals(List.of(), service.save(request).getTerms().getParts());
	}

	@Test
	void termsThatAreMissingOrWrongComeBackAsProblemsAndNothingIsSaved() {
		BondSaveRequestDto request = bond(false);
		request.getTerms().setIsin("INE123");
		request.getTerms().setFaceValue(null);
		request.getTerms().setCouponPercent(new BigDecimal("100"));
		request.getTerms().setPayoutFrequency(null);
		request.getTerms().setMaturityDate("2026-11-27");
		request.getTerms().setIssueDate("soon");
		request.getHolding().setQuantity(BigDecimal.ZERO);

		BondDto result = service.save(request);

		assertEquals(List.of("The ISIN has 12 characters, like INE00XL07015.", "Give the face value of one bond.", "Give the coupon rate in percent a year (0 to 100).",
				"Choose how often the interest is paid.", "Give how many bonds you hold.", "The issue date is not a date.", "The maturity date must be after the day you bought it."), result.getProblems());
		assertFalse(result.isSaved());
		verifyNoInteractions(investments, dao);

		request = bond(false);
		request.setBoughtOn(LocalDate.now(InterestEngine.IST).plusDays(1).toString());
		assertEquals(List.of("The day you bought it cannot be in the future."), service.save(request).getProblems());
		request.getHolding().setAssetClass("indian_equity");
		BondSaveRequestDto share = request;
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.save(share)).getMessage());
	}

	@Test
	void aSaveStoresTheHoldingFirstThenItsIsinPurchaseDayTermsAndCalendar() {
		HoldingDto saved = new HoldingDto();
		saved.setAccountId(ACCOUNT);
		saved.setInstrumentId(INSTRUMENT);
		BondSaveRequestDto request = bond(false);
		when(investments.saveHolding(request.getHolding())).thenReturn(saved);
		WealthBondHoldingEntity stored = new WealthBondHoldingEntity();
		stored.setAccountId(ACCOUNT);
		stored.setInstrumentId(INSTRUMENT);
		stored.setName("B.N. Agritech Limited");
		stored.setIsin(ISIN);
		stored.setQuantity(BigDecimal.ONE);
		stored.setFaceValue(new BigDecimal("10000.00"));
		stored.setCouponRate(new BigDecimal("0.097500"));
		stored.setMaturityDate(Date.valueOf("2028-11-27"));
		stored.setSourceUrls("https://one.example/bond\nhttps://two.example/bond");
		when(dao.findBondsByUser(USER)).thenReturn(List.of(stored));
		when(dao.findPayoutsByUser(USER)).thenReturn(List.of());

		BondDto result = service.save(request);

		ArgumentCaptor<WealthBondHoldingEntity> bond = ArgumentCaptor.forClass(WealthBondHoldingEntity.class);
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WealthBondPayoutEntity>> payouts = ArgumentCaptor.forClass(List.class);
		verify(dao).saveBond(eq("owner"), bond.capture(), payouts.capture());
		assertEquals(ACCOUNT, bond.getValue().getAccountId());
		assertEquals(INSTRUMENT, bond.getValue().getInstrumentId());
		assertEquals(ISIN, bond.getValue().getIsin());
		assertEquals(Date.valueOf("2026-12-01"), bond.getValue().getBoughtOn());
		assertEquals(new BigDecimal("0.097500"), bond.getValue().getCouponRate());
		assertEquals("quarterly", bond.getValue().getPayoutFrequency());
		assertEquals(Date.valueOf("2028-11-27"), bond.getValue().getMaturityDate());
		assertNull(bond.getValue().getIssueDate());
		assertEquals("https://one.example/bond\nhttps://two.example/bond", bond.getValue().getSourceUrls());
		assertEquals(9, payouts.getValue().size());
		assertEquals(Date.valueOf("2027-02-27"), payouts.getValue().get(0).getDueOn());
		assertEquals("interest", payouts.getValue().get(0).getKind());
		assertEquals(new BigDecimal("245.75"), payouts.getValue().get(0).getExpectedAmount());
		assertTrue(result.isSaved());
		assertEquals(INSTRUMENT, result.getInstrumentId());
		assertEquals(0, new BigDecimal("9.75").compareTo(result.getTerms().getCouponPercent()));
		assertEquals(List.of("https://one.example/bond", "https://two.example/bond"), result.getTerms().getSourceUrls());
	}

	@Test
	void aHoldingTheInvestmentsServiceRefusesIsNotGivenTerms() {
		BondSaveRequestDto request = bond(false);
		when(investments.saveHolding(any())).thenThrow(new KarthiException(BaseError.HOLDING_ACCOUNT_INVALID));

		assertEquals(BaseError.HOLDING_ACCOUNT_INVALID, assertThrows(KarthiException.class, () -> service.save(request)).getMessage());
		verify(dao, never()).saveBond(any(), any(), any());
	}

	@Test
	void theListShowsEachBondWithItsNextExpectedPayoutAndABondWithoutTermsAsItIs() {
		LocalDate today = LocalDate.now(InterestEngine.IST);
		WealthBondHoldingEntity withTerms = new WealthBondHoldingEntity();
		withTerms.setAccountId(ACCOUNT);
		withTerms.setInstrumentId(INSTRUMENT);
		withTerms.setName("B.N. Agritech Limited");
		withTerms.setQuantity(BigDecimal.ONE);
		withTerms.setBoughtOn(Date.valueOf("2026-12-01"));
		withTerms.setCouponRate(new BigDecimal("0.100000"));
		withTerms.setMaturityDate(Date.valueOf(today.plusDays(40)));
		WealthBondHoldingEntity bare = new WealthBondHoldingEntity();
		bare.setAccountId(ACCOUNT);
		bare.setInstrumentId("11111111-1111-1111-1111-111111111111");
		bare.setName("Typed before terms");
		when(dao.findBondsByUser(USER)).thenReturn(List.of(withTerms, bare));
		when(dao.findPayoutsByUser(USER)).thenReturn(List.of(payout(today.minusDays(50), "interest", "100.00", "expected"), payout(today.plusDays(10), "interest", "90.00", "received"),
				payout(today.plusDays(40), "interest", "110.00", "expected"), payout(today.plusDays(40), "principal", "10000.00", "expected")));

		List<BondDto> bonds = service.list().getBonds();

		assertEquals(2, bonds.size());
		assertEquals(4, bonds.get(0).getPayouts().size());
		assertEquals(today.plusDays(40).toString(), bonds.get(0).getNextPayoutOn());
		assertEquals(new BigDecimal("10110.00"), bonds.get(0).getNextPayoutAmount());
		assertEquals("2026-12-01", bonds.get(0).getBoughtOn());
		assertEquals(new BigDecimal("10"), bonds.get(0).getTerms().getCouponPercent());
		assertNull(bonds.get(1).getTerms());
		assertNull(bonds.get(1).getNextPayoutOn());
		assertEquals(List.of(), bonds.get(1).getPayouts());
	}

	private static WealthBondPayoutEntity payout(LocalDate dueOn, String kind, String amount, String status) {
		WealthBondPayoutEntity row = new WealthBondPayoutEntity();
		row.setAccountId(ACCOUNT);
		row.setInstrumentId(INSTRUMENT);
		row.setDueOn(Date.valueOf(dueOn));
		row.setKind(kind);
		row.setExpectedAmount(new BigDecimal(amount));
		row.setStatus(status);
		return row;
	}
}

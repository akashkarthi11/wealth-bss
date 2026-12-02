package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthInterestDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthInterestLinkEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestSetupEntity;
import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfInterestAccrualService;
import com.wealth.bss.serviceinterface.IfInterestAccrualService.Outcome;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.account.FdTermsDto;
import com.wealth.common.model.dto.interest.InterestAccountRequestDto;
import com.wealth.common.model.dto.interest.InterestAccountResultDto;
import com.wealth.common.model.dto.interest.InterestSourceDto;
import com.wealth.common.model.dto.interest.InterestViewDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class InterestServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String ACCOUNT = "22222222-2222-2222-2222-222222222222";
	private static final String PAYOUT = "99999999-9999-9999-9999-999999999999";
	private static final String PRODUCT = "33333333-3333-3333-3333-333333333333";
	// 30 Nov 2026, 10:00 India time.
	private static final Clock NOW = Clock.fixed(Instant.parse("2026-11-30T04:30:00Z"), InterestEngine.IST);

	private IfWealthInterestDao dao;
	private IfWealthAccountDao accounts;
	private IfInterestAccrualService accrual;
	private IfNexusReadService nexus;
	private InterestServiceImple service;

	@BeforeEach
	void setUp() {
		RequestHeaderUtil.setUserId(USER);
		dao = mock(IfWealthInterestDao.class);
		accounts = mock(IfWealthAccountDao.class);
		accrual = mock(IfInterestAccrualService.class);
		nexus = mock(IfNexusReadService.class);
		// a read runs its loader, as a cache miss does
		when(nexus.remember(anyString(), anyString(), any(), any(), any())).thenAnswer(call -> ((Supplier<?>) call.getArgument(4)).get());
		service = new InterestServiceImple(dao, accounts, accrual, nexus, NOW);
		when(dao.createSource(any())).thenReturn(true);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private WealthAccountEntity account(String subtype) {
		WealthAccountEntity a = new WealthAccountEntity();
		a.setId(ACCOUNT);
		a.setUserId(USER);
		a.setBankName("HDFC");
		a.setAccountName("Salary");
		a.setSubtypeCode(subtype);
		a.setStatus("active");
		when(accounts.findById(argThat((PaginationDto p) -> p != null && ACCOUNT.equals(p.getId()) && USER.equals(p.getUserId())))).thenReturn(a);
		return a;
	}

	private static InterestAccountRequestDto savingsRequest(String frequency, String percent) {
		InterestAccountRequestDto r = new InterestAccountRequestDto();
		r.setAccountId(ACCOUNT);
		r.setCreditFrequency(frequency);
		r.setAnnualRatePercent(percent == null ? null : new BigDecimal(percent));
		return r;
	}

	private static void code(String expected, Runnable call) {
		KarthiException e = assertThrows(KarthiException.class, call::run);
		assertEquals(expected, e.getMessage());
	}

	@Test
	void aNewSavingsAccountGetsItsOwnProductRateAndLink() {
		account("savings");
		when(accrual.preview(USER, ACCOUNT)).thenReturn(new Outcome(ACCOUNT, "calculated", 3, 0, 0, new BigDecimal("53.42465754")));
		InterestAccountResultDto result = service.updateAccount(savingsRequest("monthly", "6.5"));
		org.mockito.ArgumentCaptor<WealthInterestSetupEntity> setup = org.mockito.ArgumentCaptor.forClass(WealthInterestSetupEntity.class);
		verify(dao).createSource(setup.capture());
		WealthInterestSetupEntity s = setup.getValue();
		assertEquals("my-" + ACCOUNT, s.getProductKey());
		assertEquals(new BigDecimal("0.06500000"), s.getAnnualRate());
		// The rate also covers the last 90 days, so recorded balances earn at once.
		assertEquals("2026-09-01", s.getRateFrom());
		assertEquals("monthly", s.getCreditFrequency());
		assertEquals("2026-11-01", s.getCreditAnchor());
		assertEquals(60, s.getBalanceMaxAgeDays());
		assertEquals("owner", s.getActor());
		assertEquals(USER, s.getUserId());
		assertTrue(result.isCreated());
		assertEquals(new BigDecimal("6.5"), result.getRatePercent());
		assertEquals("calculated", result.getPreviewStatus());
		assertEquals(3, result.getPreviewRows());
		verify(nexus).evict("accounts-overview", USER);
		verify(nexus).evict("interest-view", USER);
	}

	@Test
	void aNewDailyAccountIsRecordedByDayAndNeedsNoAnchor() {
		account("current");
		service.updateAccount(savingsRequest("daily", "4"));
		org.mockito.ArgumentCaptor<WealthInterestSetupEntity> setup = org.mockito.ArgumentCaptor.forClass(WealthInterestSetupEntity.class);
		verify(dao).createSource(setup.capture());
		assertEquals("day", setup.getValue().getRecordMode());
		assertNull(setup.getValue().getCreditAnchor());
	}

	@Test
	void theRequestIsChecked() {
		code(BaseError.INVALID_REQUEST, () -> service.updateAccount(null));
		InterestAccountRequestDto bad = savingsRequest("monthly", "6.5");
		bad.setAccountId("not-an-id");
		code(BaseError.INVALID_REQUEST, () -> service.updateAccount(bad));
		code(BaseError.WEALTH_ACCOUNT_NOT_FOUND, () -> service.updateAccount(savingsRequest("monthly", "6.5")));
		account("credit_card");
		code(BaseError.INTEREST_ACCOUNT_INVALID, () -> service.updateAccount(savingsRequest("monthly", "6.5")));
		account("savings");
		code(BaseError.INTEREST_FREQUENCY_INVALID, () -> service.updateAccount(savingsRequest("weekly", "6.5")));
		code(BaseError.INTEREST_RATE_INVALID, () -> service.updateAccount(savingsRequest("monthly", "0")));
		code(BaseError.INTEREST_RATE_INVALID, () -> service.updateAccount(savingsRequest("monthly", "100.5")));
		code(BaseError.INTEREST_RATE_INVALID, () -> service.updateAccount(savingsRequest("monthly", null)));
		InterestAccountRequestDto date = savingsRequest("monthly", "6.5");
		date.setCreditAnchor("01/12/2026");
		code(BaseError.INTEREST_DATE_INVALID, () -> service.updateAccount(date));
		InterestAccountRequestDto far = savingsRequest("monthly", "6.5");
		far.setCreditAnchor("2030-01-01");
		code(BaseError.INTEREST_DATE_INVALID, () -> service.updateAccount(far));
		InterestAccountRequestDto age = savingsRequest("monthly", "6.5");
		age.setBalanceMaxAgeDays(121);
		code(BaseError.INTEREST_SETTING_INVALID, () -> service.updateAccount(age));
		InterestAccountRequestDto mode = savingsRequest("daily", "6.5");
		mode.setRecordMode("weekly");
		code(BaseError.INTEREST_SETTING_INVALID, () -> service.updateAccount(mode));
		verify(dao, never()).createSource(any());
		verify(dao, never()).updateSource(any());
	}

	@Test
	void anAccountThatFollowsAPublishedRateKeepsItsRate() {
		account("savings");
		WealthInterestLinkEntity link = new WealthInterestLinkEntity();
		link.setProductId(PRODUCT);
		link.setProductKey("slice");
		link.setProductOwner(null);
		when(dao.findLinkOf(ACCOUNT)).thenReturn(link);
		code(BaseError.INTEREST_RATE_FIXED, () -> service.updateAccount(savingsRequest("daily", "6.5")));
		verify(dao, never()).updateSource(any());
		// How it is paid can still change, with no rate sent.
		service.updateAccount(savingsRequest("monthly", null));
		verify(dao).updateSource(argThat(s -> "monthly".equals(s.getCreditFrequency()) && s.getAnnualRate() == null && PRODUCT.equals(s.getProductId()) && !s.isOwnProduct()));
	}

	@Test
	void aNewRateClosesTheOpenPeriodTheDayBefore() {
		account("savings");
		WealthInterestLinkEntity link = new WealthInterestLinkEntity();
		link.setProductId(PRODUCT);
		link.setProductKey("my-" + ACCOUNT);
		link.setProductOwner(USER);
		when(dao.findLinkOf(ACCOUNT)).thenReturn(link);
		WealthInterestRateEntity open = new WealthInterestRateEntity();
		open.setId("44444444-4444-4444-4444-444444444444");
		open.setAnnualRate(new BigDecimal("0.06500000"));
		open.setEffectiveFrom("2026-09-01");
		when(dao.findOpenRate("my-" + ACCOUNT)).thenReturn(open);
		InterestAccountRequestDto request = savingsRequest("monthly", "7");
		InterestAccountResultDto result = service.updateAccount(request);
		verify(dao).updateSource(argThat(s -> new BigDecimal("0.07000000").equals(s.getAnnualRate()) && "2026-11-30".equals(s.getRateFrom())
				&& "44444444-4444-4444-4444-444444444444".equals(s.getOpenRateId()) && s.isOwnProduct()));
		assertEquals(new BigDecimal("7"), result.getRatePercent());
		assertEquals(new BigDecimal("6.5"), result.getPreviousPercent());
		// The same rate again changes nothing; a start on or before the open period is refused.
		InterestAccountRequestDto same = savingsRequest("monthly", "6.5");
		service.updateAccount(same);
		verify(dao).updateSource(argThat(s -> s.getAnnualRate() == null));
		InterestAccountRequestDto early = savingsRequest("monthly", "8");
		early.setEffectiveFrom("2026-09-01");
		code(BaseError.INTEREST_RATE_START_INVALID, () -> service.updateAccount(early));
	}

	private static InterestAccountRequestDto depositRequest(String payout, String payTo) {
		InterestAccountRequestDto r = new InterestAccountRequestDto();
		r.setAccountId(ACCOUNT);
		r.setAnnualRatePercent(new BigDecimal("7.1"));
		FdTermsDto terms = new FdTermsDto();
		terms.setPrincipal(new BigDecimal("100000"));
		terms.setBookedOn(Date.from(Instant.parse("2026-11-01T00:00:00Z")));
		terms.setMaturityOn(Date.from(Instant.parse("2027-11-01T00:00:00Z")));
		terms.setPayout(payout);
		r.setFdTerms(terms);
		r.setPayoutAccountId(payTo);
		return r;
	}

	@Test
	void aDepositSavesItsTermsAndItsRateFromTheBookingDay() {
		account("fixed_deposit");
		service.updateAccount(depositRequest("cumulative", null));
		org.mockito.ArgumentCaptor<WealthInterestSetupEntity> setup = org.mockito.ArgumentCaptor.forClass(WealthInterestSetupEntity.class);
		verify(dao).createSource(setup.capture());
		WealthInterestSetupEntity s = setup.getValue();
		assertEquals("2026-11-01", s.getFdBookedOn());
		assertEquals("2027-11-01", s.getFdMaturityOn());
		assertEquals("cumulative", s.getFdPayout());
		assertEquals("quarterly", s.getFdCompounding());
		assertEquals("on_maturity", s.getCreditFrequency());
		assertEquals("2026-11-01", s.getRateFrom());
		assertEquals(new BigDecimal("100000"), s.getFdPrincipal());
		assertNull(s.getPayoutAccountId());
	}

	@Test
	void aPaidOutDepositNeedsOneOfTheUsersOwnAccounts() {
		account("fixed_deposit");
		code(BaseError.INTEREST_PAYOUT_INVALID, () -> service.updateAccount(depositRequest("monthly", null)));
		code(BaseError.INTEREST_PAYOUT_INVALID, () -> service.updateAccount(depositRequest("monthly", PAYOUT)));
		when(dao.isPayoutAccount(USER, PAYOUT)).thenReturn(true);
		service.updateAccount(depositRequest("monthly", PAYOUT));
		verify(dao).createSource(argThat(s -> PAYOUT.equals(s.getPayoutAccountId()) && "monthly".equals(s.getCreditFrequency()) && "simple".equals(s.getFdCompounding())));
	}

	@Test
	void depositTermsAreChecked() {
		account("fixed_deposit");
		InterestAccountRequestDto reversed = depositRequest("cumulative", null);
		reversed.getFdTerms().setMaturityOn(Date.from(Instant.parse("2026-10-01T00:00:00Z")));
		code(BaseError.FD_TERMS_INVALID, () -> service.updateAccount(reversed));
		InterestAccountRequestDto none = depositRequest("cumulative", null);
		none.getFdTerms().setPrincipal(BigDecimal.ZERO);
		code(BaseError.FD_TERMS_INVALID, () -> service.updateAccount(none));
		InterestAccountRequestDto word = depositRequest("weekly", null);
		code(BaseError.FD_TERMS_INVALID, () -> service.updateAccount(word));
		InterestAccountRequestDto compounding = depositRequest("cumulative", null);
		compounding.getFdTerms().setCompounding("daily");
		code(BaseError.FD_TERMS_INVALID, () -> service.updateAccount(compounding));
		verify(dao, never()).createSource(any());
	}

	@Test
	void theViewIsReadThroughTheNexusSoARepeatViewDoesNotQueryTheDatabase() {
		service.view();

		verify(nexus).remember(eq(WealthServiceConstants.NEXUS_READ_INTEREST), anyString(), eq(java.time.Duration.ofHours(4)), any(), any());
	}

	@Test
	void aPausedAccountIsNotPreviewed() {
		account("savings");
		InterestAccountRequestDto request = savingsRequest("monthly", "6.5");
		request.setPaused(true);
		InterestAccountResultDto result = service.updateAccount(request);
		assertEquals("paused", result.getPreviewStatus());
		verify(accrual, never()).preview(anyString(), anyString());
	}

	@Test
	void aFailingPreviewDoesNotUndoTheSave() {
		account("savings");
		when(accrual.preview(USER, ACCOUNT)).thenThrow(new IllegalStateException("db"));
		InterestAccountResultDto result = service.updateAccount(savingsRequest("monthly", "6.5"));
		assertTrue(result.isCreated());
		assertNull(result.getPreviewStatus());
	}

	@Test
	void theViewShowsTheOpenPeriodOfAMonthlyAccount() {
		WealthInterestLinkEntity row = new WealthInterestLinkEntity();
		row.setAccountId(ACCOUNT);
		row.setBankName("HDFC");
		row.setAccountName("Salary");
		row.setSubtypeCode("savings");
		row.setProductKey("my-" + ACCOUNT);
		row.setCreditFrequency("quarterly");
		row.setCreditAnchor("2026-10-01");
		row.setRate(new BigDecimal("0.06500000"));
		row.setAccruedMonth(new BigDecimal("12.5"));
		row.setOwn(true);
		when(dao.findOverview(USER, "2026-11")).thenReturn(List.of(row));
		when(dao.sumLedger(USER, ACCOUNT, "my-" + ACCOUNT, "2026-10-01", "2026-12-31")).thenReturn(new BigDecimal("77.777"));
		InterestViewDto view = service.view();
		assertEquals("2026-11", view.getMonth());
		assertEquals("2026-11-30", view.getToday());
		InterestSourceDto s = view.getSources().get(0);
		assertEquals("savings", s.getKind());
		assertEquals(new BigDecimal("6.5"), s.getRatePercent());
		assertEquals("2026-10-01", s.getPeriodStart());
		assertEquals("2026-12-31", s.getPeriodEnd());
		assertEquals("2026-12-31", s.getNextCredit());
		assertEquals(new BigDecimal("77.78"), s.getPeriodAccrued());
		assertEquals(2, s.getMaxAgeDays());
		assertTrue(s.isOwn());
		assertTrue(view.getFrequencies().containsAll(List.of("daily", "monthly", "bimonthly", "quarterly", "half_yearly", "yearly")));
		assertEquals(List.of("cumulative", "monthly", "quarterly", "yearly"), view.getFdPayouts());
		assertEquals(60, view.getOwnMaxAgeDays());
	}

	@Test
	void aDepositWithoutTermsShowsNothingEarned() {
		WealthInterestLinkEntity row = new WealthInterestLinkEntity();
		row.setAccountId(ACCOUNT);
		row.setSubtypeCode("fixed_deposit");
		row.setProductKey("my-" + ACCOUNT);
		row.setAccruedMonth(new BigDecimal("9"));
		row.setAccruedTotal(new BigDecimal("99"));
		row.setLastAccrual("2026-11-29");
		when(dao.findOverview(USER, "2026-11")).thenReturn(List.of(row));
		InterestSourceDto s = service.view().getSources().get(0);
		assertEquals("pending_terms", s.getStatus());
		assertEquals(BigDecimal.ZERO, s.getAccruedMonth());
		assertNull(s.getLastAccrual());
	}

	@Test
	void aDepositPaidAtMaturityShowsTheMaturityDayAsTheNextPayment() {
		WealthInterestLinkEntity row = new WealthInterestLinkEntity();
		row.setAccountId(ACCOUNT);
		row.setSubtypeCode("fixed_deposit");
		row.setProductKey("my-" + ACCOUNT);
		row.setFdPrincipal(new BigDecimal("100000"));
		row.setFdBookedOn("2026-11-01");
		row.setFdMaturityOn("2027-11-01");
		row.setFdPayout("cumulative");
		row.setLinkFrequency("on_maturity");
		when(dao.findOverview(USER, "2026-11")).thenReturn(List.of(row));
		when(dao.sumLedger(USER, ACCOUNT, "my-" + ACCOUNT, "2026-11-01", "2026-11-30")).thenReturn(new BigDecimal("534.246"));
		InterestSourceDto s = service.view().getSources().get(0);
		assertEquals("fd", s.getKind());
		assertEquals("2027-11-01", s.getNextCredit());
		assertNull(s.getPeriodEnd());
		assertEquals(new BigDecimal("534.25"), s.getPeriodAccrued());
	}

	@Test
	void theViewCarriesTheLedgerByDayForTheLastSixMonths() {
		com.wealth.bss.common.model.entity.WealthInterestDayEntity day = new com.wealth.bss.common.model.entity.WealthInterestDayEntity();
		day.setDay("2026-11-29");
		day.setAccountId(ACCOUNT);
		day.setAmount(new BigDecimal("17.80821918"));
		when(dao.findDays(USER, "2026-06-03")).thenReturn(List.of(day));
		InterestViewDto view = service.view();
		assertEquals(1, view.getDays().size());
		assertEquals("2026-11-29", view.getDays().get(0).getDay());
		assertEquals(ACCOUNT, view.getDays().get(0).getAccountId());
		assertEquals(new BigDecimal("17.80821918"), view.getDays().get(0).getAmount());
	}
}

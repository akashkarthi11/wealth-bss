package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.function.Supplier;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao;
import com.wealth.bss.common.model.dao.IfWealthBillDao;
import com.wealth.bss.common.model.dao.IfWealthTransactionDao;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthAccountSubtypeEntity;
import com.wealth.bss.common.model.entity.WealthBillCandidateEntity;
import com.wealth.bss.common.model.entity.WealthBillOccurrenceEntity;
import com.wealth.bss.common.model.entity.WealthSubscriptionEntity;
import com.wealth.bss.common.model.entity.WealthSubscriptionSuggestionEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.bills.AlertConfirmRequestDto;
import com.wealth.common.model.dto.bills.AlertsDto;
import com.wealth.common.model.dto.bills.SubscriptionRequestDto;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionLinkRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionStatusRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The alerts and subscriptions of one user, on 1 December 2026 (India time). An alert shows 5 days before its date; a payment found in the transactions clears it.
class BillsServiceImpleTest {

	private static final String USER = "11111111-1111-1111-1111-111111111111";
	private static final String CARD = "22222222-2222-2222-2222-222222222222";
	private static final String SAVINGS = "33333333-3333-3333-3333-333333333333";
	private static final String OCC = "44444444-4444-4444-4444-444444444444";
	private static final String SUB = "55555555-5555-5555-5555-555555555555";
	private static final String TX1 = "66666666-6666-6666-6666-666666666666";
	private static final String TX2 = "77777777-7777-7777-7777-777777777777";

	private IfWealthBillDao bills;
	private IfWealthAccountDao accounts;
	private IfWealthTransactionDao transactions;
	private IfWealthAccountBalanceDao balances;
	private IfNexusReadService nexus;
	private BillsServiceImple service;

	@BeforeEach
	void setUp() {
		RequestHeaderUtil.setUserId(USER);
		bills = mock(IfWealthBillDao.class);
		accounts = mock(IfWealthAccountDao.class);
		transactions = mock(IfWealthTransactionDao.class);
		balances = mock(IfWealthAccountBalanceDao.class);
		Clock clock = Clock.fixed(Instant.parse("2026-12-01T05:00:00Z"), ZoneId.of("Asia/Kolkata"));
		// the nexus is not under test here: every read runs its loader, as a cache miss does
		nexus = mock(IfNexusReadService.class);
		when(nexus.remember(anyString(), anyString(), any(), any(), any())).thenAnswer(call -> ((Supplier<?>) call.getArgument(4)).get());
		service = new BillsServiceImple(bills, accounts, transactions, balances, nexus, clock);
		WealthAccountSubtypeEntity card = new WealthAccountSubtypeEntity();
		card.setCode("credit_card");
		card.setCategory("LIABILITY");
		WealthAccountSubtypeEntity savings = new WealthAccountSubtypeEntity();
		savings.setCode("savings");
		savings.setCategory("CASA");
		when(accounts.findAllSubtypes()).thenReturn(List.of(card, savings));
		when(accounts.findByUser(any())).thenReturn(List.of(card(5, 20)));
		WealthAccountBalanceEntity owed = new WealthAccountBalanceEntity();
		owed.setAccountId(CARD);
		owed.setBalance(new BigDecimal("72146"));
		when(balances.findLatestByUser(any())).thenReturn(List.of(owed));
		when(bills.findSubscriptions(USER)).thenReturn(List.of());
		when(bills.ensureCardObligation(eq(USER), eq(CARD), anyString())).thenReturn("obl-card");
		when(bills.findOpenOccurrences(eq(USER), anyString())).thenReturn(List.of());
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static WealthAccountEntity card(Integer dueDay, Integer billDay) {
		WealthAccountEntity account = new WealthAccountEntity();
		account.setId(CARD);
		account.setUserId(USER);
		account.setAccountName("Slice Credit Card");
		account.setSubtypeCode("credit_card");
		account.setStatus("active");
		account.setDueDay(dueDay);
		account.setBillDay(billDay);
		return account;
	}

	private static WealthBillOccurrenceEntity cardDue(String day) {
		WealthBillOccurrenceEntity row = new WealthBillOccurrenceEntity();
		row.setId(OCC);
		row.setObligationId("obl-card");
		row.setDueDate(day);
		row.setExpectedAmount(new BigDecimal("0.01"));
		row.setKind("card");
		row.setTitle("Slice Credit Card");
		row.setAccountId(CARD);
		return row;
	}

	private static WealthBillOccurrenceEntity subscriptionDue(String day) {
		WealthBillOccurrenceEntity row = new WealthBillOccurrenceEntity();
		row.setId(OCC);
		row.setObligationId("obl-sub");
		row.setDueDate(day);
		row.setExpectedAmount(new BigDecimal("199.00"));
		row.setKind("subscription");
		row.setTitle("Netflix");
		row.setSubscriptionId(SUB);
		return row;
	}

	private static WealthSubscriptionEntity subscription(String nextDue, String frequency) {
		WealthSubscriptionEntity row = new WealthSubscriptionEntity();
		row.setId(SUB);
		row.setUserId(USER);
		row.setProviderKey("netflix");
		row.setProviderName("Netflix");
		row.setMandateKey("manual");
		row.setAmount(new BigDecimal("199.00"));
		row.setFrequency(frequency);
		row.setStatus("active");
		row.setNextDueDate(nextDue);
		row.setSourceAccountId(SAVINGS);
		row.setObligationId("obl-sub");
		return row;
	}

	private static WealthBillCandidateEntity candidate(String id, String day, String amount) {
		WealthBillCandidateEntity row = new WealthBillCandidateEntity();
		row.setTransactionId(id);
		row.setDay(day);
		row.setDescription("payment");
		row.setAmount(new BigDecimal(amount));
		row.setAccount("Slice Credit Card");
		return row;
	}

	private static String code(Runnable call) {
		return assertThrows(KarthiException.class, call::run).getMessage();
	}

	// ---- Alerts ----

	@Test
	void aCardPaymentDueInThe5DaysIsMadeAndOnePaymentSinceTheBillDateLinksItAndClearsTheAlert() {
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(cardDue("2026-12-05")));
		when(bills.findCardPayments(USER, CARD, "2026-11-20")).thenReturn(List.of(candidate(TX1, "2026-12-01", "20000")));
		when(bills.markPaid(USER, OCC, TX1, new BigDecimal("20000"))).thenReturn(true);

		AlertsDto result = service.alerts();

		verify(bills).ensureOccurrence(USER, "obl-card", "2026-12-05", new BigDecimal("0.01"));
		verify(bills).markPaid(USER, OCC, TX1, new BigDecimal("20000"));
		assertEquals(1, result.getLinked());
		assertTrue(result.getItems().isEmpty());
		assertEquals(5, result.getWindowDays());
	}

	@Test
	void theAlertsAreReadThroughTheNexusSoARepeatViewDoesNotQueryTheDatabase() {
		service.alerts();

		verify(nexus).remember(eq(WealthServiceConstants.NEXUS_READ_ALERTS), eq("2026-12-01"), eq(java.time.Duration.ofHours(4)), any(), any());
	}

	@Test
	void changingASubscriptionDropsTheStoredAlerts() {
		when(bills.findSubscription(USER, SUB)).thenReturn(new WealthSubscriptionEntity());
		when(bills.setSubscriptionStatus(USER, SUB, "paused")).thenReturn(true);

		SubscriptionStatusRequestDto request = new SubscriptionStatusRequestDto();
		request.setId(SUB);
		request.setStatus("paused");
		service.setSubscriptionStatus(request);

		verify(nexus).evict(WealthServiceConstants.NEXUS_READ_ALERTS, USER);
	}

	@Test
	void aDateMoreThan5DaysAwayMakesNoAlert() {
		when(accounts.findByUser(any())).thenReturn(List.of(card(20, 5)));

		service.alerts();

		verify(bills, never()).ensureOccurrence(anyString(), anyString(), anyString(), any());
	}

	@Test
	void aPaymentWithNothingFoundStaysAnOpenAlertWithTheDaysLeftAndTheBilledAmount() {
		WealthAccountEntity billed = card(5, 20);
		billed.setBilledAmount(new BigDecimal("18500"));
		when(accounts.findByUser(any())).thenReturn(List.of(billed));
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(cardDue("2026-12-05")));
		when(bills.findCardPayments(any(), any(), any())).thenReturn(List.of());

		AlertsDto result = service.alerts();

		assertEquals(1, result.getItems().size());
		assertEquals("open", result.getItems().get(0).getState());
		assertEquals(4, result.getItems().get(0).getDaysLeft());
		assertEquals(new BigDecimal("18500"), result.getItems().get(0).getAmount());
		verify(bills).ensureOccurrence(USER, "obl-card", "2026-12-05", new BigDecimal("18500"));
		verify(bills, never()).markPaid(anyString(), anyString(), anyString(), any());
	}

	@Test
	void aCardThatOwesNothingMakesNoAlertEvenWithADueDay() {
		WealthBillOccurrenceEntity waiting = cardDue("2026-12-05");
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(waiting));
		when(balances.findLatestByUser(any())).thenReturn(List.of());
		AlertsDto result = service.alerts();
		assertTrue(result.getItems().isEmpty(), "no billed amount and no balance owed");
		verify(bills, never()).ensureOccurrence(anyString(), anyString(), anyString(), any());
		verify(bills, never()).findCardPayments(any(), any(), any());

		WealthAccountBalanceEntity zero = new WealthAccountBalanceEntity();
		zero.setAccountId(CARD);
		zero.setBalance(BigDecimal.ZERO);
		when(balances.findLatestByUser(any())).thenReturn(List.of(zero));
		assertTrue(service.alerts().getItems().isEmpty(), "a balance of zero owes nothing");
	}

	@Test
	void aBilledAmountOfZeroMeansNothingIsDueEvenWhenTheBalanceIsOwed() {
		WealthAccountEntity paidBill = card(5, 20);
		paidBill.setBilledAmount(BigDecimal.ZERO);
		when(accounts.findByUser(any())).thenReturn(List.of(paidBill));
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(cardDue("2026-12-05")));

		assertTrue(service.alerts().getItems().isEmpty());
	}

	@Test
	void severalPossiblePaymentsAreNotLinkedByThemselvesTheAlertAsksTheUser() {
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(cardDue("2026-12-05")));
		when(bills.findCardPayments(USER, CARD, "2026-11-20")).thenReturn(List.of(candidate(TX1, "2026-11-25", "5000"), candidate(TX2, "2026-12-01", "20000")));

		AlertsDto result = service.alerts();

		assertEquals(0, result.getLinked());
		assertEquals("check", result.getItems().get(0).getState());
		assertEquals(2, result.getItems().get(0).getCandidates().size());
		verify(bills, never()).markPaid(anyString(), anyString(), anyString(), any());
	}

	@Test
	void aPaymentThatIsPastItsDateAndUnpaidStaysWithNegativeDaysLeft() {
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(cardDue("2026-11-28")));
		when(bills.findCardPayments(any(), any(), any())).thenReturn(List.of());

		assertEquals(-3, service.alerts().getItems().get(0).getDaysLeft());
	}

	@Test
	void aSubscriptionPaidMovesItsNextPaymentDateOnePeriodAndTheAlertGoes() {
		when(bills.findSubscriptions(USER)).thenReturn(List.of(subscription("2026-12-03", "monthly")));
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(subscriptionDue("2026-12-03")));
		when(bills.findSubscriptionPayments(USER, SAVINGS, "2026-11-28", "2026-12-03", new BigDecimal("199.00"), "Netflix", SUB)).thenReturn(List.of(candidate(TX1, "2026-12-03", "199.00")));
		when(bills.markPaid(USER, OCC, TX1, new BigDecimal("199.00"))).thenReturn(true);

		AlertsDto result = service.alerts();

		verify(bills).ensureOccurrence(USER, "obl-sub", "2026-12-03", new BigDecimal("199.00"));
		verify(bills).advanceSubscription(USER, SUB, "2027-01-03");
		assertEquals(1, result.getLinked());
		assertTrue(result.getItems().isEmpty());
	}

	@Test
	void aSubscriptionWhoseDateWasChangedSinceIsNotMovedAgain() {
		when(bills.findSubscriptions(USER)).thenReturn(List.of(subscription("2027-02-03", "monthly")));
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(subscriptionDue("2026-12-03")));
		when(bills.findSubscriptionPayments(any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of(candidate(TX1, "2026-12-03", "199.00")));
		when(bills.markPaid(any(), any(), any(), any())).thenReturn(true);

		service.alerts();

		verify(bills, never()).advanceSubscription(anyString(), anyString(), anyString());
	}

	@Test
	void aPausedSubscriptionMakesNoPaymentWaitButAVariableOneWaitsWithoutAnAmount() {
		WealthSubscriptionEntity paused = subscription("2026-12-03", "monthly");
		paused.setStatus("paused");
		WealthSubscriptionEntity free = subscription("2026-12-03", "monthly");
		free.setId("88888888-8888-8888-8888-888888888888");
		free.setAmount(null);
		when(bills.findSubscriptions(USER)).thenReturn(List.of(paused, free));

		service.alerts();

		verify(bills, never()).ensureOccurrence(USER, "obl-sub", "2026-12-03", new BigDecimal("199.00"));
		verify(bills).ensureOccurrence(USER, "obl-sub", "2026-12-03", new BigDecimal("0.01"));
	}

	@Test
	void aVariableSubscriptionOnACardShowsTheCardsBilledAmountAndNothingIsMatchedToIt() {
		WealthSubscriptionEntity variable = subscription("2026-12-05", "monthly");
		variable.setAmount(null);
		WealthBillOccurrenceEntity waiting = subscriptionDue("2026-12-05");
		waiting.setExpectedAmount(new BigDecimal("0.01"));
		waiting.setTitle("Slice Credit Card - Total Due");
		waiting.setAccountId(CARD);
		WealthAccountEntity billed = card(5, 20);
		billed.setBilledAmount(new BigDecimal("26132"));
		when(accounts.findByUser(any())).thenReturn(List.of(billed));
		when(bills.findSubscriptions(USER)).thenReturn(List.of(variable));
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(waiting));

		AlertsDto result = service.alerts();

		assertEquals(1, result.getItems().size());
		assertEquals(new BigDecimal("26132"), result.getItems().get(0).getAmount());
		assertEquals("open", result.getItems().get(0).getState());
		verify(bills, never()).findSubscriptionPayments(any(), any(), any(), any(), any(), any(), any());
	}

	private void totalDueAfterPayment(String paid) {
		WealthSubscriptionEntity variable = subscription("2026-12-05", "monthly");
		variable.setAmount(null);
		WealthBillOccurrenceEntity waiting = subscriptionDue("2026-12-05");
		waiting.setExpectedAmount(new BigDecimal("0.01"));
		waiting.setTitle("Slice Credit Card - Total Due");
		waiting.setAccountId(CARD);
		WealthAccountEntity billed = card(5, 20);
		billed.setBilledAmount(new BigDecimal("26132"));
		billed.setCardAmountsAsOf(java.sql.Timestamp.from(java.time.LocalDate.of(2026, 11, 30).atTime(12, 0).atZone(java.time.ZoneId.of("Asia/Kolkata")).toInstant()));
		com.wealth.bss.common.model.entity.WealthCardDayEntity day = new com.wealth.bss.common.model.entity.WealthCardDayEntity();
		day.setDay("2026-12-01");
		day.setSpent(BigDecimal.ZERO);
		day.setPaid(new BigDecimal(paid));
		when(accounts.findByUser(any())).thenReturn(List.of(billed));
		when(accounts.findCardDays(any(), any(), any())).thenReturn(List.of(day));
		when(bills.findSubscriptions(USER)).thenReturn(List.of(variable));
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(waiting));
	}

	@Test
	void aCardsTotalDueShowsWhatIsLeftAfterPaymentsAndIsGoneOnceItIsPaid() {
		totalDueAfterPayment("10000");
		AlertsDto part = service.alerts();
		assertEquals(1, part.getItems().size());
		assertEquals(0, new BigDecimal("16132").compareTo(part.getItems().get(0).getAmount()), "26132 less the 10000 paid since it was set");

		totalDueAfterPayment("26131.69");
		assertTrue(service.alerts().getItems().isEmpty(), "30 paise left is rounding, not a bill");
	}

	@Test
	void aCardsTotalDueThatIsPaidIsClosedAndItsNextPaymentDateMovesOneMonthOn() {
		totalDueAfterPayment("26131.69");
		when(bills.skipOccurrence(any(), any())).thenReturn(true);
		assertTrue(service.alerts().getItems().isEmpty());
		verify(bills).skipOccurrence(any(), any());
		verify(bills).advanceSubscription(any(), any(), org.mockito.ArgumentMatchers.eq("2027-01-05"));
	}

	@Test
	void aVariableSubscriptionWhoseCardHasNoBilledAmountShowsNoAmount() {
		WealthSubscriptionEntity variable = subscription("2026-12-05", "monthly");
		variable.setAmount(null);
		WealthBillOccurrenceEntity waiting = subscriptionDue("2026-12-05");
		waiting.setExpectedAmount(new BigDecimal("0.01"));
		waiting.setAccountId(CARD);
		when(bills.findSubscriptions(USER)).thenReturn(List.of(variable));
		when(bills.findOpenOccurrences(USER, "2026-12-06")).thenReturn(List.of(waiting));

		assertNull(service.alerts().getItems().get(0).getAmount());
	}

	@Test
	void theUserPicksWhichTransactionPaidAnAlertAndItIsLinked() {
		when(bills.findOccurrence(USER, OCC)).thenReturn(subscriptionDue("2026-12-03"));
		WealthTransactionEntity tx = new WealthTransactionEntity();
		tx.setId(TX2);
		tx.setAmount(new BigDecimal("199.00"));
		when(transactions.findByIds(USER, List.of(TX2))).thenReturn(List.of(tx));
		when(bills.findSubscriptions(USER)).thenReturn(List.of(subscription("2026-12-03", "yearly")));
		when(bills.markPaid(USER, OCC, TX2, new BigDecimal("199.00"))).thenReturn(true);
		AlertConfirmRequestDto request = new AlertConfirmRequestDto();
		request.setAlertId(OCC);
		request.setTransactionId(TX2);

		service.confirm(request);

		verify(bills).markPaid(USER, OCC, TX2, new BigDecimal("199.00"));
		verify(bills).advanceSubscription(USER, SUB, "2027-12-03");
	}

	@Test
	void confirmRefusesABadRequestAnUnknownAlertAndATransactionThatIsNotTheirs() {
		AlertConfirmRequestDto bad = new AlertConfirmRequestDto();
		bad.setAlertId("x");
		bad.setTransactionId(TX1);
		assertEquals(BaseError.INVALID_REQUEST, code(() -> service.confirm(bad)));
		assertEquals(BaseError.INVALID_REQUEST, code(() -> service.confirm(null)));

		AlertConfirmRequestDto ask = new AlertConfirmRequestDto();
		ask.setAlertId(OCC);
		ask.setTransactionId(TX1);
		assertEquals(BaseError.BILL_ALERT_NOT_FOUND, code(() -> service.confirm(ask)));

		when(bills.findOccurrence(USER, OCC)).thenReturn(cardDue("2026-12-05"));
		when(transactions.findByIds(USER, List.of(TX1))).thenReturn(List.of());
		assertEquals(BaseError.TRANSACTION_INVALID, code(() -> service.confirm(ask)));
		verify(bills, never()).markPaid(anyString(), anyString(), anyString(), any());
	}

	@Test
	void aSubscriptionFarFromItsDateIsLinkedByHandAndItsNextDateMovesOn() {
		when(bills.findSubscription(USER, SUB)).thenReturn(subscription("2026-12-20", "monthly"));
		WealthTransactionEntity tx = new WealthTransactionEntity();
		tx.setId(TX2);
		tx.setAmount(new BigDecimal("199.00"));
		when(transactions.findByIds(USER, List.of(TX2))).thenReturn(List.of(tx));
		when(bills.findOpenOccurrences(USER, "2026-12-20")).thenReturn(List.of(subscriptionDue("2026-12-20")));
		when(bills.markPaid(USER, OCC, TX2, new BigDecimal("199.00"))).thenReturn(true);
		SubscriptionLinkRequestDto request = new SubscriptionLinkRequestDto();
		request.setId(SUB);
		request.setTransactionId(TX2);

		service.linkSubscriptionPayment(request);

		verify(bills).ensureOccurrence(USER, "obl-sub", "2026-12-20", new BigDecimal("199.00"));
		verify(bills).releasePayment(USER, "obl-sub", TX2);
		verify(bills).markPaid(USER, OCC, TX2, new BigDecimal("199.00"));
		verify(bills).advanceSubscription(USER, SUB, "2027-01-20");
		verify(nexus).evict(anyString(), eq(USER));
	}

	@Test
	void aNextDateStandingOnABillAlreadyPaidIsOpenedAgainLinkedAndMovesOn() {
		when(bills.findSubscription(USER, SUB)).thenReturn(subscription("2026-12-20", "monthly"));
		WealthTransactionEntity tx = new WealthTransactionEntity();
		tx.setId(TX2);
		tx.setAmount(new BigDecimal("199.00"));
		when(transactions.findByIds(USER, List.of(TX2))).thenReturn(List.of(tx));
		when(bills.reopenOccurrence(USER, "obl-sub", "2026-12-20")).thenAnswer(call -> {
			when(bills.findOpenOccurrences(USER, "2026-12-20")).thenReturn(List.of(subscriptionDue("2026-12-20")));
			return true;
		});
		when(bills.markPaid(USER, OCC, TX2, new BigDecimal("199.00"))).thenReturn(true);
		SubscriptionLinkRequestDto request = new SubscriptionLinkRequestDto();
		request.setId(SUB);
		request.setTransactionId(TX2);

		service.linkSubscriptionPayment(request);

		verify(bills).advanceSubscription(USER, SUB, "2027-01-20");
	}

	@Test
	void linkingBySubscriptionRefusesABadRequestAnUnknownSubscriptionAndATransactionThatIsNotTheirs() {
		SubscriptionLinkRequestDto bad = new SubscriptionLinkRequestDto();
		bad.setId("x");
		bad.setTransactionId(TX1);
		assertEquals(BaseError.INVALID_REQUEST, code(() -> service.linkSubscriptionPayment(bad)));
		assertEquals(BaseError.INVALID_REQUEST, code(() -> service.linkSubscriptionPayment(null)));

		SubscriptionLinkRequestDto ask = new SubscriptionLinkRequestDto();
		ask.setId(SUB);
		ask.setTransactionId(TX1);
		assertEquals(BaseError.BILL_SUBSCRIPTION_NOT_FOUND, code(() -> service.linkSubscriptionPayment(ask)));

		when(bills.findSubscription(USER, SUB)).thenReturn(subscription("2026-12-20", "monthly"));
		when(transactions.findByIds(USER, List.of(TX1))).thenReturn(List.of());
		assertEquals(BaseError.TRANSACTION_INVALID, code(() -> service.linkSubscriptionPayment(ask)));
		verify(bills, never()).markPaid(anyString(), anyString(), anyString(), any());
	}

	@Test
	void recentPaymentsToPickFromAreListedForTheCallersSubscriptionOnly() {
		IdRequestDto request = new IdRequestDto();
		request.setId(SUB);
		assertEquals(BaseError.BILL_SUBSCRIPTION_NOT_FOUND, code(() -> service.subscriptionPayments(request)));

		when(bills.findSubscription(USER, SUB)).thenReturn(subscription("2026-12-20", "monthly"));
		WealthBillCandidateEntity linkedTo = candidate("tx-linked", "2026-12-16", "199.00");
		linkedTo.setLinkedOn("2026-12-14");
		when(bills.findRecentPayments(USER, "2026-09-02", new BigDecimal("199.00"), "obl-sub")).thenReturn(List.of(candidate(TX1, "2026-12-15", "199.00"), candidate("tx-far", "2026-11-20", "199.00"), candidate("tx-edge", "2026-12-25", "199.00"), candidate("tx-out", "2026-12-26", "199.00"), linkedTo));

		assertEquals(3, service.subscriptionPayments(request).getPayments().size());
		assertEquals("2026-12-14", linkedTo.getLinkedOn());
		assertEquals(TX1, service.subscriptionPayments(request).getPayments().get(0).getTransactionId());
	}

	@Test
	void theBillDateBeforeADueDateAndOnePeriodAfterADate() {
		assertEquals(LocalDate.of(2026, 11, 20), BillsServiceImple.billDateBefore(20, LocalDate.of(2026, 12, 5)));
		assertEquals(LocalDate.of(2026, 12, 2), BillsServiceImple.billDateBefore(2, LocalDate.of(2026, 12, 5)));
		assertEquals(LocalDate.of(2026, 2, 28), BillsServiceImple.billDateBefore(31, LocalDate.of(2026, 3, 5)));
		assertEquals(LocalDate.of(2026, 11, 5), BillsServiceImple.billDateBefore(null, LocalDate.of(2026, 12, 5)));
		assertEquals(LocalDate.of(2027, 2, 28), BillsServiceImple.nextDate(LocalDate.of(2027, 1, 31), "monthly"));
		assertEquals(LocalDate.of(2026, 12, 10), BillsServiceImple.nextDate(LocalDate.of(2026, 12, 3), "weekly"));
		assertEquals(LocalDate.of(2027, 3, 3), BillsServiceImple.nextDate(LocalDate.of(2026, 12, 3), "quarterly"));
		assertEquals(LocalDate.of(2027, 6, 3), BillsServiceImple.nextDate(LocalDate.of(2026, 12, 3), "half_yearly"));
		assertNull(BillsServiceImple.nextDate(LocalDate.of(2026, 12, 3), "as_presented"));
	}

	// ---- Subscriptions ----

	private static SubscriptionRequestDto request(String name, String amount, String frequency, String next, String account) {
		SubscriptionRequestDto request = new SubscriptionRequestDto();
		request.setName(name);
		request.setAmount(amount == null ? null : new BigDecimal(amount));
		request.setFrequency(frequency);
		request.setNextDueOn(next);
		request.setAccountId(account);
		return request;
	}

	@Test
	void aNewSubscriptionIsSavedWithAKeyFromItsNameAndTheScreenComesBack() {
		when(bills.insertSubscription(any())).thenReturn(SUB);
		when(accounts.findById(any())).thenReturn(card(5, 20));

		SubscriptionsDto result = service.saveSubscription(request("  Netflix HD ", "199", "monthly", "2026-12-20", CARD));

		verify(bills).insertSubscription(org.mockito.ArgumentMatchers.argThat(e -> USER.equals(e.getUserId()) && "netflix-hd".equals(e.getProviderKey()) && "manual-netflix-hd".equals(e.getMandateKey()) && "Netflix HD".equals(e.getProviderName())
				&& new BigDecimal("199.00").equals(e.getAmount()) && "monthly".equals(e.getFrequency()) && CARD.equals(e.getSourceAccountId()) && "2026-12-20".equals(e.getNextDueDate())));
		assertTrue(result.getSubscriptions().isEmpty());
	}

	@Test
	void aSubscriptionOnACreditCardMayHaveNoAmountAndOnAnyOtherAccountItMust() {
		when(bills.insertSubscription(any())).thenReturn(SUB);
		when(accounts.findById(any())).thenReturn(card(5, 20));

		service.saveSubscription(request("Slice Credit Card - Total Due", null, "monthly", "2026-12-05", CARD));

		verify(bills).insertSubscription(org.mockito.ArgumentMatchers.argThat(e -> e.getAmount() == null && CARD.equals(e.getSourceAccountId())));
		WealthAccountEntity savings = card(5, 20);
		savings.setSubtypeCode("savings");
		when(accounts.findById(any())).thenReturn(savings);
		assertEquals(BaseError.BILL_SUBSCRIPTION_INVALID, code(() -> service.saveSubscription(request("Rent", null, "monthly", "2026-12-05", SAVINGS))));
	}

	@Test
	void aBadSubscriptionOrAnAccountThatIsNotTheirsIsRefused() {
		for (SubscriptionRequestDto bad : List.of(request("", "199", "monthly", "2026-12-20", null), request("Netflix", null, "monthly", "2026-12-20", null), request("Netflix", "0", "monthly", "2026-12-20", null),
				request("Netflix", "199", "fortnightly", "2026-12-20", null), request("Netflix", "199", "monthly", "not a date", null), request("Netflix", "199", "monthly", "2031-01-01", null),
				request("Netflix", "199", "monthly", "2020-01-01", null), request("***", "199", "monthly", "2026-12-20", null))) {
			assertEquals(BaseError.BILL_SUBSCRIPTION_INVALID, code(() -> service.saveSubscription(bad)), bad.getName() + bad.getFrequency() + bad.getNextDueOn());
		}
		assertEquals(BaseError.INVALID_REQUEST, code(() -> service.saveSubscription(null)));
		when(accounts.findById(any())).thenReturn(null);
		assertEquals(BaseError.BILL_SUBSCRIPTION_INVALID, code(() -> service.saveSubscription(request("Netflix", "199", "monthly", "2026-12-20", SAVINGS))));
		verify(bills, never()).insertSubscription(any());
	}

	@Test
	void aNameAlreadyASubscriptionIsRefusedAndAnUnknownIdIsNotFound() {
		when(bills.insertSubscription(any())).thenReturn(null);
		assertEquals(BaseError.BILL_SUBSCRIPTION_EXISTS, code(() -> service.saveSubscription(request("Netflix", "199", "monthly", "2026-12-20", null))));
		SubscriptionRequestDto change = request("Netflix", "249", "monthly", "2026-12-20", null);
		change.setId(SUB);
		assertEquals(BaseError.BILL_SUBSCRIPTION_NOT_FOUND, code(() -> service.saveSubscription(change)));
		when(bills.findSubscription(USER, SUB)).thenReturn(subscription("2026-12-03", "monthly"));
		when(bills.updateSubscription(any())).thenReturn(true);
		service.saveSubscription(change);
		verify(bills).updateSubscription(org.mockito.ArgumentMatchers.argThat(e -> SUB.equals(e.getId()) && new BigDecimal("249.00").equals(e.getAmount())));
	}

	@Test
	void movingASubscriptionsNextDateForwardClosesItsPaymentsStillWaitingForAnEarlierDate() {
		when(bills.findSubscription(USER, SUB)).thenReturn(subscription("2026-11-10", "monthly"));
		when(bills.updateSubscription(any())).thenReturn(true);
		SubscriptionRequestDto change = request("Netflix", "199", "monthly", "2026-12-10", SAVINGS);
		change.setId(SUB);
		when(accounts.findById(any())).thenReturn(card(5, 20));

		service.saveSubscription(change);

		verify(bills).skipWaitingBefore(USER, "obl-sub", "2026-12-10");
	}

	@Test
	void savingASubscriptionWithTheSameNextDateClosesNothing() {
		when(bills.findSubscription(USER, SUB)).thenReturn(subscription("2026-12-10", "monthly"));
		when(bills.updateSubscription(any())).thenReturn(true);
		SubscriptionRequestDto change = request("Netflix", "249", "monthly", "2026-12-10", SAVINGS);
		change.setId(SUB);
		when(accounts.findById(any())).thenReturn(card(5, 20));

		service.saveSubscription(change);

		verify(bills, never()).skipWaitingBefore(anyString(), anyString(), anyString());
	}

	@Test
	void skippingAWaitingPaymentClosesItMovesItsSubscriptionOnAndDropsTheStoredAlerts() {
		when(bills.findOccurrence(USER, OCC)).thenReturn(subscriptionDue("2026-11-10"));
		when(bills.skipOccurrence(USER, OCC)).thenReturn(true);
		when(bills.findSubscription(USER, SUB)).thenReturn(subscription("2026-11-10", "monthly"));
		com.wealth.common.model.dto.IdRequestDto request = new com.wealth.common.model.dto.IdRequestDto();
		request.setId(OCC);

		service.skip(request);

		verify(bills).skipOccurrence(USER, OCC);
		verify(bills).advanceSubscription(USER, SUB, "2026-12-10");
		verify(nexus).evict(WealthServiceConstants.NEXUS_READ_ALERTS, USER);
	}

	@Test
	void skippingAPaymentThatIsNotWaitingOrNotTheirsIsRefused() {
		com.wealth.common.model.dto.IdRequestDto request = new com.wealth.common.model.dto.IdRequestDto();
		request.setId(OCC);
		assertEquals(BaseError.BILL_ALERT_NOT_FOUND, code(() -> service.skip(request)));
		when(bills.findOccurrence(USER, OCC)).thenReturn(subscriptionDue("2026-11-10"));
		when(bills.skipOccurrence(USER, OCC)).thenReturn(false);
		assertEquals(BaseError.BILL_ALERT_NOT_FOUND, code(() -> service.skip(request)));
		request.setId("not-an-id");
		assertEquals(BaseError.INVALID_REQUEST, code(() -> service.skip(request)));
		assertEquals(BaseError.INVALID_REQUEST, code(() -> service.skip(null)));
	}

	@Test
	void theStatusIsChangedForTheirOwnSubscriptionOnly() {
		SubscriptionStatusRequestDto request = new SubscriptionStatusRequestDto();
		request.setId(SUB);
		request.setStatus("paused");
		when(bills.setSubscriptionStatus(USER, SUB, "paused")).thenReturn(true);
		service.setSubscriptionStatus(request);
		verify(bills).setSubscriptionStatus(USER, SUB, "paused");

		request.setStatus("gone");
		assertEquals(BaseError.INVALID_REQUEST, code(() -> service.setSubscriptionStatus(request)));
		request.setStatus("cancelled");
		when(bills.setSubscriptionStatus(USER, SUB, "cancelled")).thenReturn(false);
		assertEquals(BaseError.BILL_SUBSCRIPTION_NOT_FOUND, code(() -> service.setSubscriptionStatus(request)));
	}

	@Test
	void theRepeatingChargesThatAreNotSubscriptionsYetAreSuggestedWithTheirNextDate() {
		when(bills.findSubscriptions(USER)).thenReturn(List.of(subscription("2026-12-03", "monthly")));
		WealthSubscriptionSuggestionEntity known = new WealthSubscriptionSuggestionEntity();
		known.setName("netflix");
		known.setAmount(new BigDecimal("199.00"));
		known.setCount(5);
		known.setLastOn("2026-11-03");
		WealthSubscriptionSuggestionEntity fresh = new WealthSubscriptionSuggestionEntity();
		fresh.setName("Spotify");
		fresh.setAmount(new BigDecimal("119.00"));
		fresh.setCount(4);
		fresh.setLastOn("2026-10-12");
		fresh.setAccountId(SAVINGS);
		when(bills.findSuggestions(USER, "2026-06-01", "2026-10-17")).thenReturn(List.of(known, fresh));

		SubscriptionsDto result = service.subscriptions();

		assertEquals(1, result.getSubscriptions().size());
		assertEquals(1, result.getSuggestions().size());
		assertEquals("Spotify", result.getSuggestions().get(0).getName());
		assertEquals("2026-12-12", result.getSuggestions().get(0).getNextDueOn(), "the next monthly date that is not in the past");
		assertEquals("monthly", result.getSuggestions().get(0).getFrequency());
	}

	@Test
	void skippingASubscriptionClosesItsNextPaymentAndMovesTheDateOnePeriodOn() {
		com.wealth.common.model.dto.IdRequestDto request = new com.wealth.common.model.dto.IdRequestDto();
		request.setId(SUB);
		assertEquals(BaseError.BILL_SUBSCRIPTION_NOT_FOUND, code(() -> service.skipSubscription(request)));
		WealthSubscriptionEntity paused = subscription("2026-12-20", "monthly");
		paused.setStatus("paused");
		when(bills.findSubscription(USER, SUB)).thenReturn(paused);
		assertEquals(BaseError.BILL_SUBSCRIPTION_NOT_FOUND, code(() -> service.skipSubscription(request)));
		verify(bills, never()).advanceSubscription(anyString(), anyString(), anyString());

		when(bills.findSubscription(USER, SUB)).thenReturn(subscription("2026-12-20", "monthly"));
		service.skipSubscription(request);

		verify(bills).ensureOccurrence(USER, "obl-sub", "2026-12-20", new BigDecimal("199.00"));
		verify(bills).skipWaitingBefore(USER, "obl-sub", "2026-12-21");
		verify(bills).advanceSubscription(USER, SUB, "2027-01-20");
		verify(bills, never()).markPaid(anyString(), anyString(), anyString(), any());
		verify(nexus).evict(anyString(), eq(USER));

		request.setId("x");
		assertEquals(BaseError.INVALID_REQUEST, code(() -> service.skipSubscription(request)));
	}
}

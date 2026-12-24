package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthTransactionDao;
import com.wealth.bss.common.model.dao.IfWealthTransactionWorkflowDao;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.common.model.entity.WealthTransactionWorkflowEntity;
import com.wealth.bss.config.AiAgentClient;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.transaction.BankImportResultDto;
import com.wealth.common.model.dto.transaction.BankLineDto;
import com.wealth.common.model.dto.transaction.WorkflowDecisionRequestDto;
import com.wealth.common.model.dto.transaction.WorkflowJudgeDto;
import com.wealth.common.model.dto.transaction.WorkflowJudgeRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class TransactionWorkflowServiceImpleTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String ACCOUNT = "11111111-2222-3333-4444-555555555555";
	private static final String CANDIDATE = "aaaaaaaa-2222-3333-4444-555555555555";
	private static final String ITEM = "bbbbbbbb-2222-3333-4444-555555555555";

	private IfWealthTransactionDao transactions;
	private IfWealthTransactionWorkflowDao workflow;
	private IfWealthAccountBalanceDao balances;
	private IfNexusReadService nexus;
	private IfWealthConnectionDao connections;
	private SettingsCipher cipher;
	private AiAgentClient agent;
	private TransactionWorkflowServiceImple service;

	@BeforeEach
	void setUp() {
		transactions = mock(IfWealthTransactionDao.class);
		workflow = mock(IfWealthTransactionWorkflowDao.class);
		nexus = mock(IfNexusReadService.class);
		connections = mock(IfWealthConnectionDao.class);
		cipher = mock(SettingsCipher.class);
		agent = mock(AiAgentClient.class);
		balances = mock(IfWealthAccountBalanceDao.class);
		service = new TransactionWorkflowServiceImple(transactions, workflow, mock(IfWealthAccountDao.class), balances, nexus, connections, cipher, agent);
		RequestHeaderUtil.setUserId(USER);
		when(transactions.findAccountIdsByDigits(USER, "4521")).thenReturn(List.of(ACCOUNT));
		when(transactions.insert(any())).thenAnswer(invocation -> invocation.getArgument(0));
		when(workflow.insert(any())).thenReturn(true);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	@Test
	void aPayeeCategorisedBeforeKeepsThatCategoryWhileAnUnknownPayeeKeepsTheImportDefault() {
		when(transactions.findLearnedCategory(USER, "SWIGGY")).thenReturn("Food");
		BankLineDto known = line("sms:k", "SWIGGY", "250", true);
		known.setCategory("Bank SMS");
		BankLineDto unknown = line("sms:u", "NEW SHOP", "40", true);
		unknown.setCategory("Bank SMS");

		service.importLines("alert", List.of(known, unknown));

		verify(transactions).insert(argThat(e -> "sms:k".equals(e.getExternalRef()) && "Food".equals(e.getCategory())));
		verify(transactions).insert(argThat(e -> "sms:u".equals(e.getExternalRef()) && "Bank SMS".equals(e.getCategory())));
	}

	@Test
	void aRuleTheUserMadeBeatsTheOldMemoryAndSkipsALineWhoseSourceChoseItsOwnCategory() {
		when(transactions.findLearnedCategory(USER, "SWIGGY*ORDER 8841")).thenReturn("Old memory");
		when(transactions.findRuleCategory(USER, "SWIGGY*ORDER 8841", "expense")).thenReturn("Food");
		BankLineDto ruled = line("sms:r", "SWIGGY*ORDER 8841", "250", true);
		ruled.setCategory("Bank SMS");
		BankLineDto chosen = line("sms:c", "SWIGGY*ORDER 8841", "90", true);
		chosen.setCategory("Credit card repayment");

		service.importLines("alert", List.of(ruled, chosen));

		verify(transactions).insert(argThat(e -> "sms:r".equals(e.getExternalRef()) && "Food".equals(e.getCategory())));
		verify(transactions).insert(argThat(e -> "sms:c".equals(e.getExternalRef()) && "Credit card repayment".equals(e.getCategory())));
	}

	@Test
	void theGroupIsSettledAfterTheOwnTransferPairingAndOnlyForTheRowsThatWereStored() {
		when(transactions.insert(any())).thenAnswer(invocation -> {
			WealthTransactionEntity stored = invocation.getArgument(0);
			stored.setId("sms:a".equals(stored.getExternalRef()) ? CANDIDATE : ITEM);
			return "sms:gone".equals(stored.getExternalRef()) ? null : stored;
		});
		BankLineDto first = line("sms:a", "ZERODHA BROKING", "5000", true);
		BankLineDto second = line("sms:b", "NEW SHOP", "40", true);
		BankLineDto gone = line("sms:gone", "OTHER SHOP", "41", true);

		service.importLines("alert", List.of(first, second, gone));

		org.mockito.InOrder order = org.mockito.Mockito.inOrder(transactions);
		order.verify(transactions).markSelfTransfers(USER, 10);
		order.verify(transactions).groupByCategory(USER, List.of(CANDIDATE, ITEM));
	}

	@Test
	void anImportThatStoresNothingSettlesNoGroup() {
		when(transactions.findReferences(eq(USER), any())).thenReturn(List.of("sms:old"));

		service.importLines("alert", List.of(line("sms:old", "SWIGGY", "250", true)));

		verify(transactions, never()).groupByCategory(any(), any());
	}

	@Test
	void aRuleIsLookedUpForTheKindOfTheLineSoARefundDoesNotTakeTheSpendingCategory() {
		when(transactions.findRuleCategory(USER, "SWIGGY", "expense")).thenReturn("Food");
		BankLineDto refund = line("sms:f", "SWIGGY", "250", false);
		refund.setCategory("Bank SMS");

		service.importLines("alert", List.of(refund));

		verify(transactions).insert(argThat(e -> "sms:f".equals(e.getExternalRef()) && "Bank SMS".equals(e.getCategory())));
	}

	@Test
	void aLineReadAgainGivesItsExactTimeToTheOldRowThatHadNone() {
		when(transactions.findReferences(eq(USER), any())).thenReturn(List.of("sms:old"));
		when(transactions.setTimeIfMissing(eq(USER), eq("sms:old"), any())).thenReturn(true);
		BankLineDto again = line("sms:old", "SWIGGY", "250", true);
		again.setOccurredAt("2026-12-01T10:15:30Z");

		BankImportResultDto result = service.importLines("alert", List.of(again));

		verify(transactions).setTimeIfMissing(USER, "sms:old", java.sql.Timestamp.from(java.time.Instant.parse("2026-12-01T10:15:30Z")));
		assertEquals(1, result.getFilled());
		assertEquals(1, result.getRepeated());
	}

	@Test
	void theBalanceStatedInARecentSmsBecomesTheAccountsReportedBalanceOnceTheLineIsStored() {
		BankLineDto fresh = line("sms:bal", "SWIGGY", "250", true);
		fresh.setOccurredAt(java.time.Instant.now().minusSeconds(600).toString());
		fresh.setBalance(new BigDecimal("12345.5"));

		service.importLines("alert", List.of(fresh));

		verify(balances).insert(argThat(b -> ACCOUNT.equals(b.getAccountId()) && new BigDecimal("12345.50").compareTo(b.getBalance()) == 0 && "reported".equals(b.getStatus()) && "sms".equals(b.getEnteredBy())));
	}

	@Test
	void aBankBalanceBelowWealthsFigureOpensOneGapLineAndAMatchingBalanceClosesIt() {
		WealthAccountBalanceEntity latest = new WealthAccountBalanceEntity();
		latest.setAccountId(ACCOUNT);
		latest.setBalance(new BigDecimal("49907.99"));
		when(balances.findLatestByUser(any())).thenReturn(List.of(latest));
		BankLineDto fresh = line("sms:gap", "SWIGGY", "250", true);
		fresh.setOccurredAt(java.time.Instant.now().toString());
		fresh.setBalance(new BigDecimal("49407.99"));

		service.importLines("alert", List.of(fresh));

		verify(workflow).insert(argThat(r -> "balance_gap".equals(r.getReason()) && "balance".equals(r.getSource()) && ACCOUNT.equals(r.getAccountId()) && new BigDecimal("500.00").compareTo(r.getAmount()) == 0
				&& "debit".equals(r.getDirection()) && r.getDescription().contains("500.00 lower")));

		WealthTransactionWorkflowEntity openGap = new WealthTransactionWorkflowEntity();
		openGap.setId(ITEM);
		openGap.setSource("balance");
		openGap.setAccountId(ACCOUNT);
		openGap.setAmount(new BigDecimal("500.00"));
		openGap.setDirection("debit");
		when(workflow.findOpen(USER)).thenReturn(List.of(openGap));
		BankLineDto agreed = line("sms:same", "SWIGGY", "10", true);
		agreed.setOccurredAt(java.time.Instant.now().toString());
		agreed.setBalance(new BigDecimal("49907.99"));

		service.importLines("alert", List.of(agreed));

		verify(workflow).decide(USER, ITEM, "dismissed");
		verify(workflow, times(1)).insert(argThat(r -> "balance_gap".equals(r.getReason())));
	}

	@Test
	void anOldSmsAnUnplacedLineOrALineHeldForReviewNeverSetsABalance() {
		BankLineDto old = line("sms:old", "SWIGGY", "250", true);
		old.setOccurredAt(java.time.Instant.now().minusSeconds(3 * 24 * 3600).toString());
		old.setBalance(new BigDecimal("100"));
		BankLineDto unplaced = line("sms:none", "SWIGGY", "250", true);
		unplaced.setAccountDigits("9999");
		unplaced.setOccurredAt(java.time.Instant.now().toString());
		unplaced.setBalance(new BigDecimal("100"));
		BankLineDto doubt = line("sms:doubt", "SWIGGY", "250", true);
		doubt.setSure(false);
		doubt.setOccurredAt(java.time.Instant.now().toString());
		doubt.setBalance(new BigDecimal("100"));

		service.importLines("alert", List.of(old, unplaced, doubt));

		verify(balances, never()).insert(any());
	}

	private BankLineDto line(String ref, String description, String amount, boolean debit) {
		BankLineDto line = new BankLineDto();
		line.setRef(ref);
		line.setAccountDigits("4521");
		line.setDay("2026-11-20");
		line.setDescription(description);
		line.setAmount(new BigDecimal(amount));
		line.setDebit(debit);
		line.setSure(true);
		return line;
	}

	private WealthTransactionEntity existing(String id, String description) {
		WealthTransactionEntity entity = new WealthTransactionEntity();
		entity.setId(id);
		entity.setDescription(description);
		entity.setKind("expense");
		entity.setAmount(new BigDecimal("99.65"));
		entity.setOccurredOn("2026-11-20");
		return entity;
	}

	@Test
	void aLineWithNoDoubtIsStoredAtOnceAsAnAcceptedTransactionOnItsAccount() {
		BankImportResultDto result = service.importLines("statement", List.of(line("stmt:1", "ORACLE SINGAPORE", "99.65", true)));

		assertEquals(1, result.getStored());
		verify(transactions).insert(argThat(e -> "stmt:1".equals(e.getExternalRef()) && ACCOUNT.equals(e.getAccountId()) && "expense".equals(e.getKind())
				&& "Bank statement".equals(e.getCategory()) && "accepted".equals(e.getReviewStatus()) && new BigDecimal("99.65").equals(e.getAmount())));
		verify(workflow, never()).insert(any());
		verify(nexus).evict("transactions", USER);
	}

	@Test
	void aStoredLineLooksForItsOtherSideOfASelfTransferWithinTenMinutes() {
		when(transactions.markSelfTransfers(USER, 10)).thenReturn(2);

		service.importLines("alert", List.of(line("sms:1", "NEFT to own account", "500", true)));

		verify(transactions).markSelfTransfers(USER, 10);
		verify(nexus).evict("transactions", USER);
	}

	@Test
	void aLineThatOnlyFillsAStoredOneAlsoLooksForSelfTransfersBecauseItMayGiveTheTime() {
		WealthTransactionEntity stored = existing(CANDIDATE, "UPI to self");
		when(transactions.findStatementMatches(eq(USER), eq(ACCOUNT), any(), eq("debit"), eq("2026-11-20"))).thenReturn(List.of(stored));
		when(transactions.fillMissing(any(), any(), any(), any(), any())).thenReturn(1);
		when(transactions.markSelfTransfers(USER, 10)).thenReturn(1);

		service.importLines("statement", List.of(line("stmt:8", "UPI to self", "99.65", true)));

		verify(transactions).markSelfTransfers(USER, 10);
		verify(nexus).evict("transactions", USER);
	}

	@Test
	void aRepeatedLineChangesNothingSoNoSelfTransferSearchRuns() {
		when(transactions.findReferences(eq(USER), any())).thenReturn(List.of("sms:1"));

		service.importLines("alert", List.of(line("sms:1", "A", "10", true)));

		verify(transactions, never()).markSelfTransfers(any(), org.mockito.ArgumentMatchers.anyInt());
	}

	@Test
	void aMoneyInLineIsIncomeAndAnUnplacedAccountStillStoresIt() {
		BankLineDto credit = line("stmt:2", "SALARY", "5000", false);
		credit.setAccountDigits("");

		service.importLines("statement", List.of(credit));

		verify(transactions).findStatementMatches(USER, null, new BigDecimal("5000.00"), "credit", "2026-11-20");
		verify(transactions).insert(argThat(e -> "income".equals(e.getKind()) && e.getAccountId() == null));
	}

	@Test
	void aLineReadBeforeIsNeverStoredOrAskedAgain() {
		when(transactions.findReferences(eq(USER), any())).thenReturn(List.of("stmt:1"));
		when(workflow.findReferences(eq(USER), any())).thenReturn(List.of("stmt:2"));

		BankImportResultDto result = service.importLines("statement", List.of(line("stmt:1", "A", "10", true), line("stmt:2", "B", "10", true)));

		assertEquals(2, result.getRepeated());
		verify(transactions, never()).insert(any());
		verify(workflow, never()).insert(any());
	}

	@Test
	void theSamePaymentAsOneThatIsAlreadyThereIsNotStoredAgain() {
		when(transactions.findStatementMatches(eq(USER), eq(ACCOUNT), any(), eq("debit"), eq("2026-11-20"))).thenReturn(List.of(existing(CANDIDATE, "ORACLE SINGAPORE")));

		BankImportResultDto result = service.importLines("statement", List.of(line("stmt:3", "ORACLE SINGAPORE SG", "99.65", true)));

		assertEquals(1, result.getSame());
		verify(transactions, never()).insert(any());
		verify(workflow, never()).insert(any());
	}


	@Test
	void aPaymentThatIsAlreadyThereGivesTheStoredOneTheDetailsItLacksAndNothingElseIsChanged() {
		WealthTransactionEntity stored = existing(CANDIDATE, "ORACLE SINGAPORE");
		when(transactions.findStatementMatches(eq(USER), eq(ACCOUNT), any(), eq("debit"), eq("2026-11-20"))).thenReturn(List.of(stored));
		when(transactions.fillMissing(eq(USER), eq(stored), eq(ACCOUNT), eq(null), eq("ORACLE SINGAPORE SG"))).thenReturn(1);

		BankImportResultDto result = service.importLines("statement", List.of(line("stmt:3", "ORACLE SINGAPORE SG", "99.65", true)));

		assertEquals(1, result.getSame());
		assertEquals(1, result.getFilled());
		assertEquals(0, result.getStored());
		verify(transactions, never()).insert(any());
		verify(transactions, never()).findSameSecond(any(), any(), any(), any(), any());
	}

	@Test
	void theSameAmountInTheSameSecondIsOneTransactionWhateverTheTextSaysEvenForAnUnsureLine() {
		WealthTransactionEntity stored = existing(CANDIDATE, "UPI to Zomato");
		BankLineDto alert = line("sms:9", "ZOMATO ORDER 5521", "99.65", true);
		alert.setOccurredAt("2026-11-20T10:15:30.987Z");
		alert.setSure(false);
		java.sql.Timestamp second = java.sql.Timestamp.from(java.time.Instant.parse("2026-11-20T10:15:30Z"));
		when(transactions.findSameSecond(USER, ACCOUNT, new BigDecimal("99.65"), "debit", second)).thenReturn(List.of(stored));
		when(transactions.fillMissing(USER, stored, ACCOUNT, second, "ZOMATO ORDER 5521")).thenReturn(2);

		BankImportResultDto result = service.importLines("alert", List.of(alert));

		assertEquals(1, result.getSame());
		assertEquals(1, result.getFilled(), "one line, counted once however many details it filled");
		verify(transactions, never()).insert(any());
		verify(workflow, never()).insert(any());
		verify(transactions, never()).findStatementMatches(any(), any(), any(), any(), any());
	}

	@Test
	void aLineWithATimeButNothingAtThatSecondIsStoredWithItsTimeInSeconds() {
		BankLineDto alert = line("sms:10", "ORACLE SINGAPORE", "99.65", true);
		alert.setOccurredAt("2026-11-20T10:15:30.987Z");

		BankImportResultDto result = service.importLines("alert", List.of(alert));

		assertEquals(1, result.getStored());
		verify(transactions).insert(argThat(e -> java.sql.Timestamp.from(java.time.Instant.parse("2026-11-20T10:15:30Z")).equals(e.getOccurredAt())));
	}

	@Test
	void aTimeThatIsNotATimeIsIgnoredAndTwoLinesOfOneImportAtTheSameSecondAreOne() {
		BankLineDto bad = line("sms:11", "A", "10", true);
		bad.setOccurredAt("yesterday");
		service.importLines("alert", List.of(bad));
		verify(transactions, never()).findSameSecond(any(), any(), any(), any(), any());
		verify(transactions).insert(argThat(e -> e.getOccurredAt() == null));

		BankLineDto first = line("sms:12", "B", "20", true);
		first.setOccurredAt("2026-11-20T10:15:30Z");
		BankLineDto second = line("sms:13", "B again", "20", true);
		second.setOccurredAt("2026-11-20T10:15:30Z");
		java.sql.Timestamp at = java.sql.Timestamp.from(java.time.Instant.parse("2026-11-20T10:15:30Z"));
		when(transactions.findSameSecond(USER, ACCOUNT, new BigDecimal("20.00"), "debit", at)).thenReturn(List.of()).thenReturn(List.of(existing(CANDIDATE, "B")));

		BankImportResultDto result = service.importLines("alert", List.of(first, second));

		assertEquals(1, result.getStored());
		assertEquals(1, result.getSame());
	}
	@Test
	void aLineThatLooksLikeADuplicateGoesToReviewWithItsCandidatesAndIsNotStored() {
		when(transactions.findStatementMatches(any(), any(), any(), any(), any())).thenReturn(List.of(existing(CANDIDATE, "GROCERY MART")));

		BankImportResultDto result = service.importLines("statement", List.of(line("stmt:4", "ORACLE SINGAPORE", "99.65", true)));

		assertEquals(1, result.getReview());
		verify(workflow).insert(argThat(e -> "possible_duplicate".equals(e.getReason()) && CANDIDATE.equals(e.getCandidateIds()) && "statement".equals(e.getSource())
				&& ACCOUNT.equals(e.getAccountId()) && "debit".equals(e.getDirection())));
		verify(transactions, never()).insert(any());

		when(transactions.findStatementMatches(any(), any(), any(), any(), any())).thenReturn(List.of(existing(CANDIDATE, "ORACLE SINGAPORE"), existing("cccccccc-2222-3333-4444-555555555555", "ORACLE SINGAPORE")));
		assertEquals(1, service.importLines("statement", List.of(line("stmt:5", "ORACLE SINGAPORE", "99.65", true))).getReview(), "two candidates are a doubt even when the text is alike");
	}

	@Test
	void aFakeLookingOrUnsureLineGoesToReviewEvenWithNoMatch() {
		BankLineDto fake = line("gmail:m1", "WIN A PRIZE", "5000", false);
		fake.setSuspicious(true);
		BankLineDto unsure = line("stmt:6", "BLURRY", "10", true);
		unsure.setSure(false);

		BankImportResultDto result = service.importLines("alert", List.of(fake, unsure));

		assertEquals(2, result.getReview());
		verify(workflow).insert(argThat(e -> "suspicious".equals(e.getReason()) && "alert".equals(e.getSource())));
		verify(workflow).insert(argThat(e -> "parse_unsure".equals(e.getReason())));
		verify(transactions, never()).insert(any());
	}

	@Test
	void aLineImportedEarlierWithoutAnAccountIsGivenOneWhenItIsNowKnownAndANewLineUsesTheChosenAccount() {
		when(transactions.findReferences(eq(USER), any())).thenReturn(List.of("gmail:old", "gmail:fine"));
		when(transactions.assignAccountIfMissing(USER, "gmail:old", ACCOUNT)).thenReturn(true);
		BankImportResultDto result = service.importLines("alert", List.of(line("gmail:old", "OLD ROW", "10.00", true)));
		assertEquals(1, result.getRepeated());
		assertEquals(1, result.getMapped(), "the account was found by its digits and given to the row that had none");
		verify(nexus).evict(any(), eq(USER));

		when(transactions.assignAccountIfMissing(USER, "gmail:fine", ACCOUNT)).thenReturn(false);
		assertEquals(0, service.importLines("alert", List.of(line("gmail:fine", "HAS ONE", "10.00", true))).getMapped(), "a row that already has an account is left alone");

		BankLineDto chosen = line("stmt:new", "NEW ROW", "5.00", true);
		chosen.setAccountDigits(null);
		chosen.setAccountId(CANDIDATE);
		when(transactions.accountBelongsTo(USER, CANDIDATE)).thenReturn(true);
		service.importLines("statement", List.of(chosen));
		verify(transactions).insert(argThat(entity -> CANDIDATE.equals(entity.getAccountId()) && "stmt:new".equals(entity.getExternalRef())));
	}

	@Test
	void anAccountThatIsNotTheUsersIsRefusedAndNothingIsSaved() {
		BankLineDto foreign = line("stmt:x", "ROW", "5.00", true);
		foreign.setAccountId(CANDIDATE);
		when(transactions.accountBelongsTo(USER, CANDIDATE)).thenReturn(false);
		assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.importLines("statement", List.of(foreign))).getMessage());
		verify(transactions, never()).insert(any());
		verify(transactions, never()).assignAccountIfMissing(any(), any(), any());
	}

	@Test
	void aRaceOnTheReferenceCountsAsRepeatedAndABadLineIsRefused() {
		org.mockito.Mockito.doReturn(null).when(transactions).insert(any());
		assertEquals(1, service.importLines("statement", List.of(line("stmt:7", "A", "10", true))).getRepeated());
		when(workflow.insert(any())).thenReturn(false);
		BankLineDto doubt = line("stmt:8", "B", "10", true);
		doubt.setSure(false);
		assertEquals(1, service.importLines("statement", List.of(doubt)).getRepeated());

		for (var change : List.<java.util.function.Consumer<BankLineDto>>of(l -> l.setRef(" "), l -> l.setDay("2026-02-30"), l -> l.setDay("yesterday"), l -> l.setAmount(BigDecimal.ZERO), l -> l.setAmount(null))) {
			BankLineDto bad = line("stmt:9", "C", "10", true);
			change.accept(bad);
			assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.importLines("statement", List.of(bad))).getMessage());
		}
	}

	@Test
	void descriptionsAreAlikeWhenTheyShareWordsOrHaveNoneToCompare() {
		assertTrue(TransactionWorkflowServiceImple.similar("ORACLE SINGAPORE", "ORACLE SINGAPORE SG"));
		assertTrue(TransactionWorkflowServiceImple.similar("SWIGGY FOOD", "PAY*SWIGGY FOOD"));
		assertFalse(TransactionWorkflowServiceImple.similar("ORACLE SINGAPORE", "GROCERY MART"));
		assertTrue(TransactionWorkflowServiceImple.similar("", "ANYTHING"));
		assertTrue(TransactionWorkflowServiceImple.similar(null, null));
	}

	private void agentOn() {
		WealthConnectionEntity row = new WealthConnectionEntity();
		row.setProvider("ai-agent");
		row.setBaseUrl("https://ai-agent.test");
		row.setEnabled(true);
		row.setCredentialEnc("enc");
		when(connections.findAll()).thenReturn(List.of(row));
		when(cipher.decrypt("enc")).thenReturn("agent-secret");
	}

	private static WorkflowJudgeRequestDto judgeRequest(String id) {
		WorkflowJudgeRequestDto request = new WorkflowJudgeRequestDto();
		request.setId(id);
		return request;
	}

	private static com.fasterxml.jackson.databind.JsonNode json(String text) {
		try {
			return new com.fasterxml.jackson.databind.ObjectMapper().readTree(text);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	void theAiAgentIsAskedAboutAnOpenLineWithTextAmountDayAndDirectionOnlyAndItsSuggestionIsReturned() {
		agentOn();
		WealthTransactionEntity candidate = existing(CANDIDATE, "ORACLE SINGAPORE");
		candidate.setAccountId(ACCOUNT);
		when(workflow.find(USER, ITEM)).thenReturn(open(CANDIDATE));
		when(transactions.findByIds(USER, List.of(CANDIDATE))).thenReturn(List.of(candidate));
		when(agent.judgeMatch(eq("https://ai-agent.test"), eq("agent-secret"), any())).thenReturn(json("{\"ok\":true,\"verdict\":\"same\",\"candidateId\":\"" + CANDIDATE + "\",\"reason\":\"Same shop.\",\"confidence\":91}"));

		WorkflowJudgeDto out = service.judge(judgeRequest(ITEM));

		assertEquals("same", out.getVerdict());
		assertEquals(CANDIDATE, out.getCandidateId());
		assertEquals("Same shop.", out.getReason());
		assertEquals(91, out.getConfidence());
		verify(agent).judgeMatch(eq("https://ai-agent.test"), eq("agent-secret"), argThat(body -> {
			String text = body.toString();
			return body.path("line").path("amount").decimalValue().compareTo(new BigDecimal("99.65")) == 0 && "2026-11-20".equals(body.path("line").path("day").asText())
					&& "debit".equals(body.path("line").path("direction").asText()) && "ORACLE SINGAPORE".equals(body.path("line").path("description").asText())
					&& body.path("candidates").get(0).path("sameAccount").asBoolean() && !text.contains(ACCOUNT) && !text.contains(USER);
		}));
		verify(workflow, never()).insert(any());
		verify(transactions, never()).insert(any());
	}

	@Test
	void aSuggestionForATransactionThatWasNotAskedAboutIsNotUsedAndTroubleWithTheAgentGivesANoteNotAnError() {
		agentOn();
		when(workflow.find(USER, ITEM)).thenReturn(open(CANDIDATE));
		when(transactions.findByIds(USER, List.of(CANDIDATE))).thenReturn(List.of(existing(CANDIDATE, "ORACLE SINGAPORE")));
		when(agent.judgeMatch(any(), any(), any())).thenReturn(json("{\"ok\":true,\"verdict\":\"same\",\"candidateId\":\"cccccccc-2222-3333-4444-555555555555\",\"reason\":\"x\"}"));
		WorkflowJudgeDto invented = service.judge(judgeRequest(ITEM));
		assertEquals("unsure", invented.getVerdict());
		assertEquals(null, invented.getCandidateId());

		org.mockito.Mockito.doThrow(new AgentFailure("AI_DEFERRED", 5000, "busy")).when(agent).judgeMatch(any(), any(), any());
		WorkflowJudgeDto busy = service.judge(judgeRequest(ITEM));
		assertEquals(null, busy.getVerdict());
		assertTrue(busy.getNote().contains("busy"));
		org.mockito.Mockito.doThrow(new AgentFailure("UNREACHABLE", 0)).when(agent).judgeMatch(any(), any(), any());
		assertTrue(service.judge(judgeRequest(ITEM)).getNote().contains("Decide it yourself"));
	}

	@Test
	void withoutAnAgentACandidateOrAnOpenLineOfTheUsersThereIsNoSuggestion() {
		when(workflow.find(USER, ITEM)).thenReturn(open(CANDIDATE));
		when(transactions.findByIds(USER, List.of(CANDIDATE))).thenReturn(List.of(existing(CANDIDATE, "X")));
		when(connections.findAll()).thenReturn(List.of());
		assertTrue(service.judge(judgeRequest(ITEM)).getNote().contains("not set up"));
		verify(agent, never()).judgeMatch(any(), any(), any());

		when(transactions.findByIds(USER, List.of(CANDIDATE))).thenReturn(List.of());
		assertEquals(BaseError.WORKFLOW_DECISION_INVALID, assertThrows(KarthiException.class, () -> service.judge(judgeRequest(ITEM))).getMessage());

		when(workflow.find(USER, ITEM)).thenReturn(null);
		assertEquals(BaseError.WORKFLOW_NOT_FOUND, assertThrows(KarthiException.class, () -> service.judge(judgeRequest(ITEM))).getMessage());
		WealthTransactionWorkflowEntity decided = open(CANDIDATE);
		decided.setStatus("merged");
		when(workflow.find(USER, ITEM)).thenReturn(decided);
		assertEquals(BaseError.WORKFLOW_NOT_FOUND, assertThrows(KarthiException.class, () -> service.judge(judgeRequest(ITEM))).getMessage());
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.judge(judgeRequest("not-an-id"))).getMessage());
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.judge(null)).getMessage());
	}

	private WealthTransactionWorkflowEntity open(String candidates) {
		WealthTransactionWorkflowEntity row = new WealthTransactionWorkflowEntity();
		row.setId(ITEM);
		row.setStatus("open");
		row.setSource("statement");
		row.setSourceRef("stmt:4");
		row.setDescription("ORACLE SINGAPORE");
		row.setAmount(new BigDecimal("99.65"));
		row.setDirection("debit");
		row.setOccurredOn("2026-11-20");
		row.setAccountId(ACCOUNT);
		row.setCandidateIds(candidates);
		return row;
	}

	private WorkflowDecisionRequestDto decision(String decision) {
		WorkflowDecisionRequestDto request = new WorkflowDecisionRequestDto();
		request.setId(ITEM);
		request.setDecision(decision);
		return request;
	}

	@Test
	void theUserMergesAcceptsOrDismissesAnOpenLineOnce() {
		when(workflow.decide(any(), any(), any())).thenReturn(true);
		when(workflow.find(USER, ITEM)).thenReturn(open(CANDIDATE));

		assertTrue(service.decide(decision("merge")));
		verify(workflow).decide(USER, ITEM, "merged");
		verify(transactions, never()).insert(any());

		assertTrue(service.decide(decision("dismiss")));
		verify(workflow).decide(USER, ITEM, "dismissed");

		assertTrue(service.decide(decision("accept")));
		verify(transactions).insert(argThat(e -> "stmt:4".equals(e.getExternalRef()) && "expense".equals(e.getKind()) && ACCOUNT.equals(e.getAccountId()) && "accepted".equals(e.getReviewStatus())));
		verify(workflow).decide(USER, ITEM, "accepted");
		verify(nexus).evict("transactions", USER);
	}

	@Test
	void restoreUndoesADismissalWithoutWritingATransaction() {
		when(workflow.restore(USER, ITEM)).thenReturn(true);
		assertTrue(service.decide(decision("restore")));
		verify(workflow).restore(USER, ITEM);
		verify(transactions, never()).insert(any());
		verify(workflow, never()).decide(any(), any(), any());

		when(workflow.restore(USER, ITEM)).thenReturn(false);
		assertEquals(BaseError.WORKFLOW_NOT_FOUND, assertThrows(KarthiException.class, () -> service.decide(decision("restore"))).getMessage());
	}

	@Test
	void restoringADismissedBalanceGapIsRefusedWhileANewerOneIsOpenForTheSameAccount() {
		WealthTransactionWorkflowEntity old = open("");
		old.setStatus("dismissed");
		old.setSource("balance");
		when(workflow.find(USER, ITEM)).thenReturn(old);
		WealthTransactionWorkflowEntity newer = open("");
		newer.setId("22222222-2222-2222-2222-222222222222");
		newer.setSource("balance");
		when(workflow.findOpen(USER)).thenReturn(List.of(newer));

		assertEquals(BaseError.WORKFLOW_DECISION_INVALID, assertThrows(KarthiException.class, () -> service.decide(decision("restore"))).getMessage());
		verify(workflow, never()).restore(any(), any());

		newer.setAccountId("another-account");
		when(workflow.restore(USER, ITEM)).thenReturn(true);
		assertTrue(service.decide(decision("restore")));
		verify(workflow).restore(USER, ITEM);
		verify(nexus).evict("transactions", USER);
	}

	@Test
	void onAcceptTheUserMayChooseTheAccountAndOnlyTheirOwnIsTaken() {
		when(workflow.decide(any(), any(), any())).thenReturn(true);
		when(workflow.find(USER, ITEM)).thenReturn(open(""));
		WorkflowDecisionRequestDto chosen = decision("accept");
		chosen.setAccountId(CANDIDATE);
		when(transactions.accountBelongsTo(USER, CANDIDATE)).thenReturn(true);
		assertTrue(service.decide(chosen));
		verify(transactions).insert(argThat(e -> CANDIDATE.equals(e.getAccountId())));

		when(transactions.accountBelongsTo(USER, CANDIDATE)).thenReturn(false);
		assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.decide(chosen)).getMessage());
		chosen.setAccountId("nope");
		assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.decide(chosen)).getMessage());
		verify(workflow, times(1)).decide(USER, ITEM, "accepted");
	}

	@Test
	void aMergeNeedsACandidateAndAnUnknownOrDecidedLineOrDecisionIsRefused() {
		when(workflow.find(USER, ITEM)).thenReturn(open(""));
		assertEquals(BaseError.WORKFLOW_DECISION_INVALID, assertThrows(KarthiException.class, () -> service.decide(decision("merge"))).getMessage());
		assertEquals(BaseError.WORKFLOW_DECISION_INVALID, assertThrows(KarthiException.class, () -> service.decide(decision("later"))).getMessage());

		WealthTransactionWorkflowEntity done = open(CANDIDATE);
		done.setStatus("merged");
		when(workflow.find(USER, ITEM)).thenReturn(done);
		assertEquals(BaseError.WORKFLOW_NOT_FOUND, assertThrows(KarthiException.class, () -> service.decide(decision("dismiss"))).getMessage());
		when(workflow.find(USER, ITEM)).thenReturn(null);
		assertEquals(BaseError.WORKFLOW_NOT_FOUND, assertThrows(KarthiException.class, () -> service.decide(decision("dismiss"))).getMessage());

		when(workflow.find(USER, ITEM)).thenReturn(open(CANDIDATE));
		when(workflow.decide(any(), any(), any())).thenReturn(false);
		assertEquals(BaseError.WORKFLOW_NOT_FOUND, assertThrows(KarthiException.class, () -> service.decide(decision("dismiss"))).getMessage(), "decided by someone else meanwhile");

		WorkflowDecisionRequestDto bad = decision("merge");
		bad.setId("x");
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.decide(bad)).getMessage());
	}

	@Test
	void theOpenLinesAreListedWithTheTransactionsTheyMayCopy() {
		when(workflow.findOpen(USER)).thenReturn(List.of(open(CANDIDATE)));
		when(transactions.findByIds(USER, List.of(CANDIDATE))).thenReturn(List.of(existing(CANDIDATE, "GROCERY MART")));

		var items = service.list();

		assertEquals(1, items.size());
		assertEquals("statement", items.get(0).getSource());
		assertEquals(1, items.get(0).getCandidates().size());
		assertEquals("GROCERY MART", items.get(0).getCandidates().get(0).getDescription());
	}
}

package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthCategoryRuleDao;
import com.wealth.bss.common.model.entity.WealthCategoryRuleEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.transaction.CategoryNameDto;
import com.wealth.common.model.dto.transaction.CategoryRuleListDto;
import com.wealth.common.model.dto.transaction.CategorySetRequestDto;
import com.wealth.common.model.dto.transaction.CategorySetResultDto;
import com.wealth.common.model.dto.transaction.CategorySimilarDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class CategoryRulesServiceImpleTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String THIS = "11111111-1111-1111-1111-111111111111";
	private static final String OTHER = "22222222-2222-2222-2222-222222222222";
	private static final String THIRD = "33333333-3333-3333-3333-333333333333";
	private static final String LOCKED_ROW = "44444444-4444-4444-4444-444444444444";
	private static final String ALREADY = "55555555-5555-5555-5555-555555555555";
	private IfWealthCategoryRuleDao dao;
	private IfNexusReadService nexus;
	private CategoryRulesServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthCategoryRuleDao.class);
		nexus = mock(IfNexusReadService.class);
		service = new CategoryRulesServiceImple(dao, nexus);
		RequestHeaderUtil.setUserId(USER);
		when(dao.findOwnTransaction(USER, THIS)).thenReturn(row(THIS, "SWIGGY*ORDER 8841", "Bank alert", "expense"));
		when(dao.findTransactionsOfKind(USER, "expense")).thenReturn(List.of(row(THIS, "SWIGGY*ORDER 8841", "Bank alert", "expense"), row(OTHER, "Swiggy*Order 9920", "Bank SMS", "expense"),
				row(THIRD, "SWIGGY*ORDER 1000", "Bank statement", "expense"), row(LOCKED_ROW, "Swiggy order refund", "Cashback", "expense"), row(ALREADY, "SWIGGY ORDER 5", "Food", "expense"),
				row("66666666-6666-6666-6666-666666666666", "Zepto 12", "Bank SMS", "expense")));
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static WealthTransactionEntity row(String id, String description, String category, String kind) {
		WealthTransactionEntity entity = new WealthTransactionEntity();
		entity.setId(id);
		entity.setDescription(description);
		entity.setCategory(category);
		entity.setKind(kind);
		return entity;
	}

	private static CategorySetRequestDto ask(String id, String category, boolean makeRule, boolean alsoPast) {
		CategorySetRequestDto request = new CategorySetRequestDto();
		request.setId(id);
		request.setCategory(category);
		request.setMakeRule(makeRule);
		request.setAlsoPast(alsoPast);
		return request;
	}

	@Test
	void similarCountsTheOtherTransactionsOfThePayeeThatWouldChangeAndSkipsLockedOnes() {
		when(dao.findRuleCategory(USER, "swiggy order", "expense")).thenReturn("Food");

		CategorySimilarDto result = service.similar(ask(THIS, "Food", false, false));

		assertEquals("swiggy order", result.getPayee());
		assertEquals(2, result.getCount());
		assertEquals("Food", result.getRuleCategory());
		assertFalse(result.isLocked());
		assertEquals(3, service.similar(ask(THIS, "", false, false)).getCount());
	}

	@Test
	void aLockedTransactionIsReportedAsLocked() {
		when(dao.findOwnTransaction(USER, LOCKED_ROW)).thenReturn(row(LOCKED_ROW, "Swiggy order refund", "Cashback", "expense"));

		assertTrue(service.similar(ask(LOCKED_ROW, "Food", false, false)).isLocked());
	}

	@Test
	void setChangesOnlyThisTransactionWhenNoRuleAndNoPastAreAsked() {
		CategorySetResultDto result = service.set(ask(THIS, "Food", false, false));

		assertEquals("Food", result.getCategory());
		assertFalse(result.isRuleSaved());
		assertEquals(0, result.getChanged());
		verify(dao).saveCategory(anyString(), eq(USER), eq("Food"), eq("expense"), eq(List.of(THIS)), isNull(), eq("expense"));
		verify(nexus).evict(anyString(), eq(USER));
	}

	@Test
	void setWithARuleAndThePastChangesTheEarlierOnesOfThePayeeOnly() {
		CategorySetResultDto result = service.set(ask(THIS, " Food ", true, true));

		assertTrue(result.isRuleSaved());
		assertEquals("swiggy order", result.getPayee());
		assertEquals(2, result.getChanged());
		ArgumentCaptor<List<String>> ids = ArgumentCaptor.forClass(List.class);
		verify(dao).saveCategory(anyString(), eq(USER), eq("Food"), eq("expense"), ids.capture(), eq("swiggy order"), eq("expense"));
		assertEquals(List.of(THIS, OTHER, THIRD), ids.getValue());
	}

	@Test
	void aRuleWithoutThePastLeavesEarlierTransactionsAlone() {
		CategorySetResultDto result = service.set(ask(THIS, "Food", true, false));

		assertTrue(result.isRuleSaved());
		assertEquals(0, result.getChanged());
		verify(dao).saveCategory(anyString(), eq(USER), eq("Food"), eq("expense"), eq(List.of(THIS)), eq("swiggy order"), eq("expense"));
	}

	@Test
	void aDescriptionWithNoPayeeSavesNoRuleAndChangesNoPast() {
		when(dao.findOwnTransaction(USER, OTHER)).thenReturn(row(OTHER, "UPI 123456", "Bank SMS", "expense"));

		CategorySetResultDto result = service.set(ask(OTHER, "Food", true, true));

		assertFalse(result.isRuleSaved());
		assertNull(result.getPayee());
		verify(dao).saveCategory(anyString(), eq(USER), eq("Food"), eq("expense"), eq(List.of(OTHER)), isNull(), eq("expense"));
	}

	@Test
	void aBlankLongLockedOrControlCategoryIsRefusedAndNothingIsWritten() {
		for (String bad : new String[] { "", "  ", "x".repeat(61), "Cashback", "Lend repayment", "Fo\u0007od" }) {
			assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.set(ask(THIS, bad, true, true))).getMessage());
		}
		verify(dao, never()).saveCategory(anyString(), anyString(), anyString(), anyString(), anyList(), any(), anyString());
	}

	@Test
	void aTransactionInALockedCategoryCannotBeChanged() {
		when(dao.findOwnTransaction(USER, LOCKED_ROW)).thenReturn(row(LOCKED_ROW, "Swiggy order refund", "Interest", "income"));

		assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.set(ask(LOCKED_ROW, "Food", false, false))).getMessage());
	}

	@Test
	void aTransactionThatIsNotTheCallersOrABadIdIsRefused() {
		assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.set(ask("99999999-9999-9999-9999-999999999999", "Food", false, false))).getMessage());
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.set(ask("not-an-id", "Food", false, false))).getMessage());
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.similar(null)).getMessage());
	}

	private static com.wealth.common.model.dto.transaction.CategoryRenameRequestDto rename(String kind, String from, String to) {
		com.wealth.common.model.dto.transaction.CategoryRenameRequestDto request = new com.wealth.common.model.dto.transaction.CategoryRenameRequestDto();
		request.setKind(kind);
		request.setFrom(from);
		request.setTo(to);
		return request;
	}

	@Test
	void renameChangesTheCategoryOfTheCallersTransactionsAndRulesAndClearsTheCache() {
		when(dao.renameCategory(anyString(), eq(USER), eq("expense"), eq("FOOD"), eq("food"), eq("expense"), eq("expense"))).thenReturn(6);

		CategorySetResultDto result = service.rename(rename(" expense ", " FOOD ", " food "));

		assertEquals(6, result.getChanged());
		assertEquals("food", result.getCategory());
		verify(dao).renameCategory(anyString(), eq(USER), eq("expense"), eq("FOOD"), eq("food"), eq("expense"), eq("expense"));
		verify(nexus).evict(anyString(), eq(USER));
	}

	@Test
	void aBlankLongLockedOrControlNameIsNeverRenamed() {
		for (var bad : List.of(rename("expense", "FOOD", " "), rename("expense", "", "food"), rename("", "FOOD", "food"), rename("expense", "FOOD", "x".repeat(61)), rename("expense", "FOOD", "Fo\u0007od"),
				rename("expense", "FOOD", "cashback"), rename("expense", "Interest", "food"), rename("income", "Credit card repayment", "Loans"))) {
			assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.rename(bad)).getMessage());
		}
		assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.rename(null)).getMessage());
		verify(dao, never()).renameCategory(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void renamingToTheSameNameIsAllowedToUnifyTheSpelling() {
		when(dao.renameCategory(anyString(), eq(USER), eq("expense"), eq("food"), eq("food"), eq("expense"), eq("expense"))).thenReturn(2);

		assertEquals(2, service.rename(rename("expense", "food", "food")).getChanged());
	}

	private static final String INVESTED = "77777777-7777-7777-7777-777777777777";

	private static CategoryNameDto name(String name, String kind, int count) {
		CategoryNameDto dto = new CategoryNameDto();
		dto.setName(name);
		dto.setKind(kind);
		dto.setCount(count);
		return dto;
	}

	private static CategorySetRequestDto askIn(String id, String category, String kind, boolean makeRule, boolean alsoPast) {
		CategorySetRequestDto request = ask(id, category, makeRule, alsoPast);
		request.setKind(kind);
		return request;
	}

	@Test
	void aSpendingPaymentPutInTheInvestmentsGroupBecomesAnInvestmentAndItsRuleStaysUnderSpending() {
		CategorySetResultDto result = service.set(askIn(THIS, "Mutual fund", "investment", true, false));

		assertTrue(result.isRuleSaved());
		verify(dao).saveCategory(anyString(), eq(USER), eq("Mutual fund"), eq("investment"), eq(List.of(THIS)), eq("swiggy order"), eq("expense"));
	}

	@Test
	void withNoGroupAskedThePaymentFollowsTheOneGroupThatAlreadyCarriesTheCategory() {
		when(dao.findCategoryKinds(USER, "Investment")).thenReturn(List.of("investment"));
		when(dao.findCategoryKinds(USER, "Both")).thenReturn(List.of("expense", "investment"));

		service.set(ask(THIS, "Investment", false, false));
		service.set(ask(THIS, "Both", false, false));
		service.set(ask(THIS, "Brand new", false, false));

		verify(dao).saveCategory(anyString(), eq(USER), eq("Investment"), eq("investment"), eq(List.of(THIS)), isNull(), eq("expense"));
		verify(dao).saveCategory(anyString(), eq(USER), eq("Both"), eq("expense"), eq(List.of(THIS)), isNull(), eq("expense"));
		verify(dao).saveCategory(anyString(), eq(USER), eq("Brand new"), eq("expense"), eq(List.of(THIS)), isNull(), eq("expense"));
	}

	@Test
	void anInvestmentMovedBackToSpendingTakesTheEarlierOnesOfThePayeeFromBothGroups() {
		when(dao.findOwnTransaction(USER, INVESTED)).thenReturn(row(INVESTED, "SWIGGY ORDER 77", "Investment", "investment"));
		when(dao.findTransactionsOfKind(USER, "investment")).thenReturn(List.of(row(INVESTED, "SWIGGY ORDER 77", "Investment", "investment"), row("88888888-8888-8888-8888-888888888888", "Swiggy order 78", "Investment", "investment")));

		CategorySetResultDto result = service.set(askIn(INVESTED, "Food", "expense", true, true));

		// The already-Food spending row stays out; the two import-default rows, this one's twin in Investments and THIS (spending, Bank alert) come along.
		assertEquals(4, result.getChanged());
		ArgumentCaptor<List<String>> ids = ArgumentCaptor.forClass(List.class);
		verify(dao).saveCategory(anyString(), eq(USER), eq("Food"), eq("expense"), ids.capture(), eq("swiggy order"), eq("expense"));
		assertEquals(List.of(INVESTED, THIS, OTHER, THIRD, "88888888-8888-8888-8888-888888888888"), ids.getValue());
	}

	@Test
	void aGroupThatIsNotMoneyOutOrAMoveOfAnotherKindIsRefused() {
		when(dao.findOwnTransaction(USER, OTHER)).thenReturn(row(OTHER, "ACME PAYROLL", "Bank SMS", "income"));

		assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.set(askIn(THIS, "Food", "income", false, false))).getMessage());
		assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.set(askIn(THIS, "Food", "transfer", false, false))).getMessage());
		assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.set(askIn(OTHER, "Salary", "investment", false, false))).getMessage());
		verify(dao, never()).saveCategory(anyString(), anyString(), anyString(), anyString(), anyList(), any(), anyString());

		service.set(askIn(OTHER, "Salary", "income", false, false));
		verify(dao).saveCategory(anyString(), eq(USER), eq("Salary"), eq("income"), eq(List.of(OTHER)), isNull(), eq("income"));
		verify(dao, never()).findCategoryKinds(anyString(), eq("Salary"));
	}

	@Test
	void similarListsTheCategoriesOfBothMoneyOutGroupsWithoutLockedNames() {
		when(dao.findCategoryNames(USER, List.of("expense", "investment"))).thenReturn(List.of(name("Food", "expense", 33), name("Cashback", "expense", 4), name("Investment", "investment", 12)));

		CategorySimilarDto result = service.similar(ask(THIS, "Bank alert", false, false));

		assertEquals(2, result.getNames().size());
		assertEquals("Food", result.getNames().get(0).getName());
		assertEquals("investment", result.getNames().get(1).getKind());
	}

	@Test
	void similarForAnIncomeAsksOnlyForIncomeCategoriesAndALockedOneGetsNone() {
		when(dao.findOwnTransaction(USER, OTHER)).thenReturn(row(OTHER, "ACME PAYROLL", "Bank SMS", "income"));
		when(dao.findCategoryNames(USER, List.of("income"))).thenReturn(List.of(name("Salary", "income", 6)));
		when(dao.findOwnTransaction(USER, LOCKED_ROW)).thenReturn(row(LOCKED_ROW, "Swiggy order refund", "Cashback", "expense"));

		assertEquals(1, service.similar(ask(OTHER, "Bank SMS", false, false)).getNames().size());
		assertTrue(service.similar(ask(LOCKED_ROW, "Food", false, false)).getNames().isEmpty());
	}

	@Test
	void aMovedCategoryTakesTheSpellingTheOtherGroupAlreadyUsesAndARenameKeepsTheNameAsked() {
		com.wealth.common.model.dto.transaction.CategoryNameDto there = new com.wealth.common.model.dto.transaction.CategoryNameDto();
		there.setName("Investment");
		there.setKind("investment");
		when(dao.findCategoryNames(USER, List.of("investment"))).thenReturn(List.of(there));
		com.wealth.common.model.dto.transaction.CategoryRenameRequestDto move = rename("expense", "investment", "investment");
		move.setToKind("investment");

		assertEquals("Investment", service.rename(move).getCategory());

		verify(dao).renameCategory(anyString(), eq(USER), eq("expense"), eq("investment"), eq("Investment"), eq("investment"), eq("expense"));

		com.wealth.common.model.dto.transaction.CategoryRenameRequestDto renamed = rename("expense", "investment", "Shares");
		renamed.setToKind("investment");
		assertEquals("Shares", service.rename(renamed).getCategory());
		verify(dao).renameCategory(anyString(), eq(USER), eq("expense"), eq("investment"), eq("Shares"), eq("investment"), eq("expense"));
	}

	@Test
	void aCategoryMovesBetweenSpendingAndInvestmentsOnlyAndKeepsItsRulesUnderSpending() {
		com.wealth.common.model.dto.transaction.CategoryRenameRequestDto move = rename("expense", "investment", "Investment");
		move.setToKind(" investment ");
		when(dao.renameCategory(anyString(), eq(USER), eq("expense"), eq("investment"), eq("Investment"), eq("investment"), eq("expense"))).thenReturn(55);

		assertEquals(55, service.rename(move).getChanged());

		com.wealth.common.model.dto.transaction.CategoryRenameRequestDto back = rename("investment", "Gold", "Gold");
		back.setToKind("expense");
		service.rename(back);
		verify(dao).renameCategory(anyString(), eq(USER), eq("investment"), eq("Gold"), eq("Gold"), eq("expense"), eq("expense"));

		for (String[] bad : new String[][] { { "expense", "income" }, { "income", "investment" }, { "expense", "liability" }, { "transfer", "expense" } }) {
			com.wealth.common.model.dto.transaction.CategoryRenameRequestDto refused = rename(bad[0], "Food", "Food");
			refused.setToKind(bad[1]);
			assertEquals(BaseError.TRANSACTION_INVALID, assertThrows(KarthiException.class, () -> service.rename(refused)).getMessage());
		}
	}

	@Test
	void rulesAreListedAndARuleIsDeletedByTheCaller() {
		WealthCategoryRuleEntity rule = new WealthCategoryRuleEntity();
		rule.setId(OTHER);
		rule.setPayee("swiggy order");
		rule.setKind("expense");
		rule.setCategory("Food");
		when(dao.findRules(USER)).thenReturn(List.of(rule));
		when(dao.deleteRule(anyString(), eq(USER), eq(OTHER))).thenReturn(true);

		CategoryRuleListDto list = service.rules();
		assertEquals(1, list.getRules().size());
		assertEquals("swiggy order", list.getRules().get(0).getPayee());
		IdRequestDto id = new IdRequestDto();
		id.setId(OTHER);
		assertTrue(service.deleteRule(id));
		id.setId("nope");
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, () -> service.deleteRule(id)).getMessage());
	}
}

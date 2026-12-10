package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthLifeDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthLifeAnswersEntity;
import com.wealth.bss.common.model.entity.WealthLifePlanEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.config.AiAgentClient;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.serviceinterface.IfAccountsService;
import com.wealth.bss.serviceinterface.IfInvestmentsService;
import com.wealth.bss.serviceinterface.IfPeopleService;
import com.wealth.common.model.dto.account.AccountDto;
import com.wealth.common.model.dto.account.AccountTotalsDto;
import com.wealth.common.model.dto.account.AccountsOverviewDto;
import com.wealth.common.model.dto.account.BankDto;
import com.wealth.common.model.dto.invest.HoldingDto;
import com.wealth.common.model.dto.invest.InvestmentsDto;
import com.wealth.common.model.dto.life.LifePlannerAnswersDto;
import com.wealth.common.model.dto.life.LifePlannerDto;
import com.wealth.common.model.dto.life.LifePlannerResultDto;
import com.wealth.common.model.dto.life.LifeViewDto;
import com.wealth.common.model.dto.people.PeopleOverviewDto;
import com.wealth.common.model.dto.people.PeopleTotalsDto;
import com.wealth.common.model.dto.people.PersonDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class LifeServiceImpleTest {

	private static final String USER_ID = "11111111-1111-1111-1111-111111111111";
	private static final Instant NOW = Instant.parse("2026-12-09T06:30:00Z");
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private IfWealthLifeDao dao;
	private IfAccountsService accounts;
	private IfInvestmentsService investments;
	private IfPeopleService people;
	private IfWealthUserDao users;
	private IfWealthConnectionDao connections;
	private SettingsCipher cipher;
	private AiAgentClient agent;
	private LifeServiceImple service;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthLifeDao.class);
		accounts = mock(IfAccountsService.class);
		investments = mock(IfInvestmentsService.class);
		people = mock(IfPeopleService.class);
		users = mock(IfWealthUserDao.class);
		connections = mock(IfWealthConnectionDao.class);
		cipher = mock(SettingsCipher.class);
		agent = mock(AiAgentClient.class);
		// the plan is made on the calling thread, so a test sees its result at once
		service = new LifeServiceImple(dao, accounts, investments, people, users, connections, cipher, agent, Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")), Runnable::run);
		RequestHeaderUtil.setUserId(USER_ID);
		WealthUserEntity user = new WealthUserEntity();
		user.setDisplayName("Karthi");
		user.setEmail("owner@example.com");
		when(users.findById(any())).thenReturn(user);
		when(dao.findRows(eq(USER_ID), any(), anyInt())).thenReturn(rows());
		when(accounts.overview()).thenReturn(overview());
		when(investments.list()).thenReturn(holdings());
		when(people.list()).thenReturn(peopleOverview());
		when(connections.findAll()).thenReturn(new ArrayList<>());
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static WealthTransactionEntity row(String kind, String category, String description, String amount, String day, String reference, String review) {
		WealthTransactionEntity row = new WealthTransactionEntity();
		row.setKind(kind);
		row.setCategory(category);
		row.setDescription(description);
		row.setAmount(new BigDecimal(amount));
		row.setOccurredOn(day);
		row.setExternalRef(reference);
		row.setReviewStatus(review);
		return row;
	}

	// four 30-day windows: salary 50,000, rent 10,000, eating out 3,000 (6,000 in the last one); one payment told by an SMS and typed in, one transfer to oneself, one to a person on the People page
	private static List<WealthTransactionEntity> rows() {
		List<WealthTransactionEntity> rows = new ArrayList<>();
		String[] days = { "2026-12-04", "2026-11-04", "2026-10-05", "2026-09-05" };
		for (int i = 0; i < days.length; i++) {
			rows.add(row("income", "Salary", "Salary credited", "50000", days[i], null, "accepted"));
			rows.add(row("expense", "Rent", "Rent", "10000", days[i], null, "accepted"));
			rows.add(row("expense", "Bank statement", "SwiggyBENGALURU", i == 0 ? "6000" : "3000", days[i], "stmt:" + i, "accepted"));
		}
		rows.add(row("expense", "Bank SMS", "Max retail", "3308", "2026-12-06", "sms:1", "pending"));
		rows.add(row("expense", "Shopping", "Max Retail", "3308", "2026-12-06", null, "accepted"));
		rows.add(row("expense", "Bank SMS", "KARTHIKEYAN SUBRAMANIAN", "40000", "2026-12-05", "sms:2", "accepted"));
		rows.add(row("expense", "Bank alert", "RAGU SIVAJI", "2000", "2026-12-07", "gmail:3", "accepted"));
		return rows;
	}

	private static AccountDto account(String subtype, String balance) {
		AccountDto account = new AccountDto();
		account.setSubtypeCode(subtype);
		account.setBalance(new BigDecimal(balance));
		return account;
	}

	private static AccountsOverviewDto overview() {
		AccountTotalsDto totals = new AccountTotalsDto();
		totals.setCasa(new BigDecimal("60000"));
		totals.setInvestment(new BigDecimal("250000"));
		totals.setLiability(new BigDecimal("30000"));
		totals.setNetWorth(new BigDecimal("280000"));
		AccountDto card = account("credit_card", "30000");
		card.setCreditLimit(new BigDecimal("200000"));
		card.setBilledAmount(new BigDecimal("12000"));
		card.setNextDueOn("2026-12-18");
		AccountDto second = account("credit_card", "0");
		second.setCreditLimit(new BigDecimal("50000"));
		second.setNextDueOn("2026-12-12");
		BankDto bank = new BankDto();
		bank.setAccounts(List.of(account("savings", "60000"), card, second));
		AccountsOverviewDto overview = new AccountsOverviewDto();
		overview.setTotals(totals);
		overview.setBanks(List.of(bank));
		return overview;
	}

	private static HoldingDto holding(String symbol, String currency, String value) {
		HoldingDto holding = new HoldingDto();
		holding.setSymbol(symbol);
		holding.setCurrency(currency);
		holding.setCurrentValue(new BigDecimal(value));
		return holding;
	}

	private static InvestmentsDto holdings() {
		InvestmentsDto dto = new InvestmentsDto();
		dto.setCurrentValue(new BigDecimal("200000"));
		dto.setGain(new BigDecimal("15000"));
		dto.setHoldings(List.of(holding("HAL", "INR", "80000"), holding("AAPL", "USD", "900000"), holding("BEL", "INR", "40000")));
		return dto;
	}

	private static PeopleOverviewDto peopleOverview() {
		PersonDto person = new PersonDto();
		person.setId("p1");
		person.setName("Ragu Sivaji");
		PeopleTotalsDto totals = new PeopleTotalsDto();
		totals.setOwed(new BigDecimal("5000"));
		totals.setOverdue(1);
		PeopleOverviewDto dto = new PeopleOverviewDto();
		dto.setPeople(List.of(person));
		dto.setTotals(totals);
		return dto;
	}

	private void agentIsSetUp() {
		WealthConnectionEntity connection = new WealthConnectionEntity();
		connection.setProvider("ai-agent");
		connection.setEnabled(true);
		connection.setBaseUrl("https://agent.example");
		connection.setCredentialEnc("enc");
		when(connections.findAll()).thenReturn(List.of(connection));
		when(cipher.decrypt("enc")).thenReturn("secret");
	}

	private static WealthLifePlanEntity plan(String status, Instant requested, String json) {
		WealthLifePlanEntity row = new WealthLifePlanEntity();
		row.setId("22222222-2222-2222-2222-222222222222");
		row.setStatus(status);
		row.setRequestedAt(Timestamp.from(requested));
		row.setPlan(json);
		return row;
	}

	@Test
	void theViewIsWorkedOutFromTheRowsAndWhereTheMoneyStandsWithNoAiCall() {
		LifeViewDto view = service.view();
		assertEquals(new BigDecimal("50000.00"), view.getIncome30());
		// rent 10,000 + eating out 6,000 + the shop once (the SMS copy is left out) + 2,000 to a person; the transfer to oneself is not spending
		assertEquals(new BigDecimal("21308.00"), view.getSpending30());
		assertEquals(1, view.getCopies());
		assertEquals(1, view.getOwnTransfers());
		assertEquals(1, view.getPendingReview());
		assertEquals(new BigDecimal("2000.00"), view.getGroups().stream().filter(group -> "people".equals(group.getKey())).findFirst().orElseThrow().getLast30());
		assertEquals(new BigDecimal("60000"), view.getCash());
		assertEquals(new BigDecimal("280000"), view.getNetWorth());
		assertEquals(new BigDecimal("250000"), view.getCardLimit());
		assertEquals(new BigDecimal("30000"), view.getCardUsed());
		assertEquals(new BigDecimal("12000"), view.getCardBilled());
		assertEquals("2026-12-18", view.getNextCardDue());
		assertEquals("HAL", view.getLargestHolding());
		assertEquals(new BigDecimal("40.0"), view.getLargestHoldingShare());
		assertEquals(new BigDecimal("5000"), view.getOwedToYou());
		assertEquals(new BigDecimal("4.6"), view.getCashMonths());
		assertFalse(view.isAgentReady());
		assertEquals("none", view.getPlan().getStatus());
		assertTrue(view.getFindings().stream().anyMatch(finding -> "group_high".equals(finding.getKind()) && "food".equals(finding.getGroup())));
		verify(agent, never()).lifePlan(any(), any(), any());
		verify(dao, never()).start(any(), any());
	}

	@Test
	void withoutTheAgentNoPlanIsStartedAndTheNoteSaysWhy() {
		LifeViewDto view = service.plan();
		assertTrue(view.getPlan().getNote().contains("not set up"));
		verify(dao, never()).start(any(), any());
		verify(agent, never()).lifePlan(any(), any(), any());
	}

	@Test
	void thePlanKeepsOnlyStepsThatNameAFindingAndCopiesTitleAndAmountFromIt() throws Exception {
		agentIsSetUp();
		when(dao.start(eq(USER_ID), anyString())).thenReturn("22222222-2222-2222-2222-222222222222");
		ArgumentCaptor<JsonNode> sent = ArgumentCaptor.forClass(JsonNode.class);
		when(agent.lifePlan(eq("https://agent.example"), eq("secret"), sent.capture())).thenAnswer(call -> {
			String food = "";
			for (JsonNode finding : ((JsonNode) call.getArgument(2)).path("findings")) {
				if (finding.path("title").asText().startsWith("Food")) {
					food = finding.path("id").asText();
				}
			}
			return MAPPER.readTree("{\"ok\":true,\"model\":\"test-model\",\"summary\":\"Eating out is the one thing\\u0007 to fix.\",\"insights\":[{\"title\":\"Swiggy again\",\"detail\":\"Paid often.\"},{\"title\":\"\",\"detail\":\"no title\"}],\"steps\":[" + "{\"finding\":\"" + food
					+ "\",\"action\":\"Set a weekly limit for eating out.\",\"why\":\"It doubled.\"}," + "{\"finding\":\"F99\",\"action\":\"Invented.\",\"why\":\"\"}," + "{\"finding\":\"" + food
					+ "\",\"action\":\"Said twice.\",\"why\":\"\"}]}");
		});
		service.plan();
		ArgumentCaptor<String> saved = ArgumentCaptor.forClass(String.class);
		verify(dao).finish(eq("22222222-2222-2222-2222-222222222222"), eq("ready"), saved.capture(), eq("test-model"), isNull());
		JsonNode plan = MAPPER.readTree(saved.getValue());
		assertEquals("Eating out is the one thing to fix.", plan.path("summary").asText());
		assertEquals(1, plan.path("insights").size());
		assertEquals("Swiggy again", plan.path("insights").get(0).path("title").asText());
		assertEquals(1, plan.path("steps").size());
		assertEquals("Food and eating out: ₹3,000 above your usual", plan.path("steps").get(0).path("title").asText());
		assertEquals(3000, plan.path("steps").get(0).path("amount").asInt());
		assertEquals("Set a weekly limit for eating out.", plan.path("steps").get(0).path("action").asText());
		// only totals leave the server: no payee, no person, no own name
		String facts = sent.getValue().toString();
		assertTrue(facts.contains("Swiggy"));
		assertFalse(facts.contains("RAGU"));
		assertFalse(facts.contains("KARTHIKEYAN"));
		assertTrue(facts.contains("People (names withheld)"));
		assertTrue(facts.contains("\"spending30\":21308.00"));
		assertNotNull(sent.getValue().path("findings").get(0).path("id").asText(null));
	}

	@Test
	void aBusyAgentOrAnAnswerWithNoSummaryEndsThePlanAsFailedWithAPlainNote() throws Exception {
		agentIsSetUp();
		when(dao.start(eq(USER_ID), anyString())).thenReturn("id-1");
		when(agent.lifePlan(any(), any(), any())).thenThrow(new AgentFailure("AI_DEFERRED", 30000));
		service.plan();
		verify(dao).finish(eq("id-1"), eq("failed"), isNull(), eq(""), contains("busy"));

		when(dao.start(eq(USER_ID), anyString())).thenReturn("id-2");
		org.mockito.Mockito.doReturn(MAPPER.readTree("{\"ok\":true,\"model\":\"m\",\"summary\":\"  \",\"steps\":[]}")).when(agent).lifePlan(any(), any(), any());
		service.plan();
		verify(dao).finish(eq("id-2"), eq("failed"), isNull(), eq("m"), contains("could not be used"));
	}

	@Test
	void aSecondRequestWhileAPlanIsBeingMadeAsksNothing() {
		agentIsSetUp();
		when(dao.start(eq(USER_ID), anyString())).thenReturn(null);
		when(dao.findLatest(USER_ID)).thenReturn(plan("making", NOW.minusSeconds(20), null));
		LifeViewDto view = service.plan();
		assertEquals("making", view.getPlan().getStatus());
		verify(agent, never()).lifePlan(any(), any(), any());
		verify(dao, never()).expire(any(), anyInt(), any());
	}

	@Test
	void aPlanLeftBeingMadeForTooLongIsClosedAndASavedPlanIsReadBack() {
		when(dao.findLatest(USER_ID)).thenReturn(plan("making", NOW.minusSeconds(600), null),
				plan("ready", NOW.minusSeconds(900), "{\"summary\":\"Keep going.\",\"steps\":[{\"findingId\":\"F1\",\"title\":\"T\",\"amount\":1200.5,\"action\":\"A\",\"why\":\"W\"}]}"));
		LifeViewDto view = service.view();
		verify(dao).expire(eq(USER_ID), eq(180), argThat(note -> note.contains("not finished")));
		assertEquals("ready", view.getPlan().getStatus());
		assertEquals("Keep going.", view.getPlan().getSummary());
		assertEquals(1, view.getPlan().getSteps().size());
		assertEquals(new BigDecimal("1200.5"), view.getPlan().getSteps().get(0).getAmount());
		assertNull(view.getPlan().getNote());
	}

	private static LifePlannerAnswersDto planner() {
		LifePlannerAnswersDto a = new LifePlannerAnswersDto();
		a.setAge(32);
		a.setRetireAge(60);
		a.setIncome(100000);
		a.setLowIncome(100000);
		a.setSpend(60000);
		a.setBank(50000);
		a.setGoal("home");
		a.setTarget(2000000);
		a.setMonths(96);
		a.setGrowth(6);
		a.setInflation(5);
		a.setMultiple(30);
		a.setBankFirst(true);
		return a;
	}

	@Test
	void plannerSaveStoresTheAnswersAgainstTheSignedInUser() throws Exception {
		LifePlannerResultDto result = service.plannerSave(planner());
		assertNull(result.getError());
		ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
		verify(dao).saveAnswers(eq(USER_ID), json.capture());
		assertEquals(32, MAPPER.readTree(json.getValue()).get("age").asInt());
		assertEquals("home", MAPPER.readTree(json.getValue()).get("goal").asText());
	}

	@Test
	void plannerSaveStoresNothingWhenTheAnswersAreInvalid() {
		LifePlannerAnswersDto bad = planner();
		bad.setAge(10);
		assertNotNull(service.plannerSave(bad).getError());
		verify(dao, never()).saveAnswers(anyString(), anyString());
	}

	@Test
	void plannerViewReturnsTheSavedAnswersAndTheirResultForThatUserOnly() throws Exception {
		WealthLifeAnswersEntity row = new WealthLifeAnswersEntity();
		row.setUserId(USER_ID);
		row.setAnswers(MAPPER.writeValueAsString(planner()));
		when(dao.findAnswers(USER_ID)).thenReturn(row);
		LifePlannerDto view = service.plannerView();
		assertNotNull(view.getSaved());
		assertEquals("home", view.getSaved().getGoal());
		assertNotNull(view.getResult().getNeed());
		assertNotNull(view.getPrefill());
		verify(dao).findAnswers(USER_ID);
	}

	@Test
	void plannerViewWithNothingSavedHasNoResultAndPlannerDeleteRemovesTheUsersRow() {
		LifePlannerDto view = service.plannerView();
		assertNull(view.getSaved());
		assertNull(view.getResult());
		service.plannerDelete();
		verify(dao).deleteAnswers(USER_ID);
	}
}

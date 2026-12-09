package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthLifeDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthLifeAnswersEntity;
import com.wealth.bss.common.model.entity.WealthLifePlanEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.config.AiAgentClient;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.LifeEngine;
import com.wealth.bss.config.LifePlanner;
import com.wealth.bss.config.PersonMatcher;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfAccountsService;
import com.wealth.bss.serviceinterface.IfInvestmentsService;
import com.wealth.bss.serviceinterface.IfLifeService;
import com.wealth.bss.serviceinterface.IfPeopleService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.account.AccountDto;
import com.wealth.common.model.dto.account.AccountsOverviewDto;
import com.wealth.common.model.dto.account.BankDto;
import com.wealth.common.model.dto.invest.HoldingDto;
import com.wealth.common.model.dto.invest.InvestmentsDto;
import com.wealth.common.model.dto.life.LifeFindingDto;
import com.wealth.common.model.dto.life.LifeGroupDto;
import com.wealth.common.model.dto.life.LifeInsightDto;
import com.wealth.common.model.dto.life.LifePlanDto;
import com.wealth.common.model.dto.life.LifePlannerAnswersDto;
import com.wealth.common.model.dto.life.LifePlannerDto;
import com.wealth.common.model.dto.life.LifePlannerResultDto;
import com.wealth.common.model.dto.life.LifeStepDto;
import com.wealth.common.model.dto.life.LifeViewDto;
import com.wealth.common.model.dto.people.PeopleOverviewDto;
import com.wealth.common.model.dto.people.PersonDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// AI Life: the figures and findings come from LifeEngine (rules, no AI); the AI agent only words a plan from them. Only totals leave the server: never a name, an account or a payee.
@Service
public class LifeServiceImple implements IfLifeService {

	private static final KarthiLogger LOGGER = new KarthiLogger(LifeServiceImple.class);
	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String CARD_SUBTYPE = "credit_card";
	private static final String RUPEES = "INR";
	private static final String NOTE_NO_AGENT = "The AI agent is not set up. Add it in Connections (provider ai-agent) and turn it on. The figures and findings below need no AI.";
	private static final String NOTE_STOPPED = "The plan was not finished: the server restarted or the AI did not answer. Ask again.";
	private static final String NOTE_BUSY = "The AI is busy. Ask again in a minute.";
	private static final String NOTE_UNREADABLE = "The AI answer could not be used. Ask again.";

	private final IfWealthLifeDao lifeDao;
	private final IfAccountsService accountsService;
	private final IfInvestmentsService investmentsService;
	private final IfPeopleService peopleService;
	private final IfWealthUserDao userDao;
	private final IfWealthConnectionDao connectionDao;
	private final SettingsCipher cipher;
	private final AiAgentClient agent;
	private final Clock clock;
	private final Executor worker;

	@Autowired
	public LifeServiceImple(IfWealthLifeDao lifeDao, IfAccountsService accountsService, IfInvestmentsService investmentsService, IfPeopleService peopleService, IfWealthUserDao userDao,
			IfWealthConnectionDao connectionDao, SettingsCipher cipher, AiAgentClient agent) {
		this(lifeDao, accountsService, investmentsService, peopleService, userDao, connectionDao, cipher, agent, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)),
				Executors.newSingleThreadExecutor(runnable -> {
					Thread thread = new Thread(runnable, "life-plan");
					thread.setDaemon(true);
					return thread;
				}));
	}

	LifeServiceImple(IfWealthLifeDao lifeDao, IfAccountsService accountsService, IfInvestmentsService investmentsService, IfPeopleService peopleService, IfWealthUserDao userDao,
			IfWealthConnectionDao connectionDao, SettingsCipher cipher, AiAgentClient agent, Clock clock, Executor worker) {
		this.lifeDao = lifeDao;
		this.accountsService = accountsService;
		this.investmentsService = investmentsService;
		this.peopleService = peopleService;
		this.userDao = userDao;
		this.connectionDao = connectionDao;
		this.cipher = cipher;
		this.agent = agent;
		this.clock = clock;
		this.worker = worker;
	}

	@Override
	public LifeViewDto view() {
		String methodName = "view";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		LifeViewDto view = figures(userId, null);
		view.setAgentReady(agentConnection() != null);
		view.setPlan(planOf(latest(userId)));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + view.getRowsRead() + " findings=" + view.getFindings().size());
		return view;
	}

	@Override
	public LifeViewDto plan() {
		String methodName = "plan";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		List<LifeEngine.Ledger> ledger = new ArrayList<>();
		LifeViewDto view = figures(userId, ledger);
		WealthConnectionEntity connection = agentConnection();
		view.setAgentReady(connection != null);
		if (connection == null) {
			LifePlanDto plan = planOf(latest(userId));
			plan.setNote(NOTE_NO_AGENT);
			view.setPlan(plan);
			return view;
		}
		ObjectNode facts = facts(view, ledger);
		List<LifeFindingDto> findings = new ArrayList<>(view.getFindings());
		latest(userId);
		String id = lifeDao.start(userId, facts.toString());
		if (id != null) {
			String baseUrl = connection.getBaseUrl();
			String secret = cipher.decrypt(connection.getCredentialEnc());
			worker.execute(() -> make(id, baseUrl, secret, facts, findings));
		}
		view.setPlan(planOf(lifeDao.findLatest(userId)));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | started=" + (id != null));
		return view;
	}

	@Override
	public LifePlannerDto plannerView() {
		String methodName = "plannerView";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		LifePlannerDto out = new LifePlannerDto();
		out.setPrefill(prefill(figures(userId, null)));
		WealthLifeAnswersEntity row = lifeDao.findAnswers(userId);
		if (row != null && !blank(row.getAnswers())) {
			try {
				LifePlannerAnswersDto saved = LifePlanner.clean(MAPPER.readValue(row.getAnswers(), LifePlannerAnswersDto.class));
				out.setSaved(saved);
				out.setSavedAt(row.getSavedAt());
				out.setResult(LifePlanner.compute(saved, LocalDate.now(clock)));
			} catch (JsonProcessingException e) {
				LOGGER.warn(WealthServiceConstants.EXITING + methodName + " | saved answers unreadable");
			}
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | saved=" + (out.getSaved() != null));
		return out;
	}

	@Override
	public LifePlannerResultDto plannerCalc(LifePlannerAnswersDto answers) {
		return LifePlanner.compute(answers == null ? new LifePlannerAnswersDto() : answers, LocalDate.now(clock));
	}

	@Override
	public LifePlannerResultDto plannerSave(LifePlannerAnswersDto answers) {
		String methodName = "plannerSave";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		LifePlannerResultDto result = LifePlanner.compute(answers == null ? new LifePlannerAnswersDto() : answers, LocalDate.now(clock));
		if (result.getError() == null) {
			try {
				lifeDao.saveAnswers(RequestHeaderUtil.getUserId(), MAPPER.writeValueAsString(answers));
			} catch (JsonProcessingException e) {
				result.setError("The answers could not be saved. Try again.");
			}
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | saved=" + (result.getError() == null));
		return result;
	}

	@Override
	public LifePlannerDto plannerDelete() {
		String methodName = "plannerDelete";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		boolean deleted = lifeDao.deleteAnswers(RequestHeaderUtil.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | deleted=" + deleted);
		return plannerView();
	}

	// The figures the planner starts from, read from the user's own data; age, goal and time are theirs to answer.
	static LifePlannerAnswersDto prefill(LifeViewDto view) {
		LifePlannerAnswersDto a = new LifePlannerAnswersDto();
		a.setIncome(num(view.getIncomePerMonth()));
		a.setLowIncome(num(view.getIncomePerMonth()));
		a.setSpend(num(view.getSpendingPerMonth()));
		a.setBank(Math.max(0, num(view.getCash())));
		a.setInvest(Math.max(0, num(view.getInvestments())));
		a.setDebts(Math.max(0, num(view.getLiabilities())));
		a.setCardLimit(num(view.getCardLimit()));
		a.setCardUsed(num(view.getCardUsed()));
		a.setBill(num(view.getCardBilled()));
		a.setBillDue(view.getNextCardDue());
		a.setRetireAge(60);
		a.setRate(18);
		a.setGoal("safety");
		a.setMonths(36);
		a.setGrowth(6);
		a.setInflation(5);
		a.setMultiple(30);
		a.setBankFirst(true);
		a.setTarget(Math.round(6 * a.getSpend()));
		a.setHave(a.getBank());
		return LifePlanner.clean(a);
	}

	private static double num(BigDecimal value) {
		return value == null ? 0 : value.doubleValue();
	}

	// The newest plan; one that has been "being made" for too long is closed as failed first, so the screen never waits for an answer that will not come.
	private WealthLifePlanEntity latest(String userId) {
		WealthLifePlanEntity row = lifeDao.findLatest(userId);
		if (row != null && WealthServiceConstants.LIFE_STATUS_MAKING.equals(row.getStatus()) && row.getRequestedAt() != null
				&& row.getRequestedAt().toInstant().plusSeconds(WealthServiceConstants.LIFE_PLAN_EXPIRY_SECONDS).isBefore(clock.instant())) {
			lifeDao.expire(userId, WealthServiceConstants.LIFE_PLAN_EXPIRY_SECONDS, NOTE_STOPPED);
			row = lifeDao.findLatest(userId);
		}
		return row;
	}

	private WealthConnectionEntity agentConnection() {
		return connectionDao.findAll().stream().filter(row -> WealthServiceConstants.AI_AGENT_PROVIDER.equals(row.getProvider()) && row.isEnabled() && !blank(row.getCredentialEnc())
				&& !blank(row.getBaseUrl())).findFirst().orElse(null);
	}

	private LifeViewDto figures(String userId, List<LifeEngine.Ledger> ledger) {
		LocalDate today = LocalDate.now(clock);
		List<LifeEngine.Row> rows = new ArrayList<>();
		for (WealthTransactionEntity row : lifeDao.findRows(userId, Date.valueOf(today.minusDays(LifeEngine.READ_DAYS)), WealthServiceConstants.LIFE_ROWS_MAX)) {
			if (row.getAmount() == null || blank(row.getOccurredOn())) {
				continue;
			}
			rows.add(new LifeEngine.Row(row.getKind(), row.getCategory(), row.getDescription(), row.getAmount(), LocalDate.parse(row.getOccurredOn()), row.getAccountId(),
					sourceOf(row.getExternalRef()), "pending".equals(row.getReviewStatus())));
		}
		PeopleOverviewDto people = peopleService.list();
		LifeEngine.Names names = new LifeEngine.Names(ownNames(userId), personTest(people));
		if (ledger != null) {
			ledger.addAll(LifeEngine.ledger(rows, today, names));
		}
		LifeViewDto view = LifeEngine.figures(rows, today, names);
		view.setAsOf(Timestamp.from(clock.instant()));
		position(view, accountsService.overview(), investmentsService.list(), people);
		LifeEngine.conclude(view);
		return view;
	}

	// Where a row came from, from the front of its reference (sms:, gmail:, stmt:); a row typed in has none.
	private static String sourceOf(String reference) {
		if (reference == null) {
			return "";
		}
		for (String source : new String[] { "sms", "gmail", "stmt" }) {
			if (reference.startsWith(source + ":")) {
				return source;
			}
		}
		return "";
	}

	// The names a transfer to oneself can carry: the display name, and the part of the sign-in email before the @.
	private List<String> ownNames(String userId) {
		PaginationDto who = new PaginationDto();
		who.setId(userId);
		WealthUserEntity user = userDao.findById(who);
		List<String> names = new ArrayList<>();
		if (user != null && !blank(user.getDisplayName())) {
			names.add(user.getDisplayName());
		}
		if (user != null && !blank(user.getEmail()) && user.getEmail().indexOf('@') > 0) {
			names.add(user.getEmail().substring(0, user.getEmail().indexOf('@')));
		}
		return names;
	}

	private static Predicate<String> personTest(PeopleOverviewDto people) {
		PersonMatcher matcher = new PersonMatcher();
		if (people != null && people.getPeople() != null) {
			for (PersonDto person : people.getPeople()) {
				matcher.add(person.getName(), person.getId());
				if (person.getAliases() != null) {
					person.getAliases().forEach(alias -> matcher.add(alias, person.getId()));
				}
			}
		}
		return description -> matcher.find(description) != null;
	}

	// Where the money stands: the bank, investment and debt totals of the Banks page, the cards' limit, dues and next due date, the biggest rupee holding and what people owe.
	private static void position(LifeViewDto view, AccountsOverviewDto overview, InvestmentsDto investments, PeopleOverviewDto people) {
		if (overview != null && overview.getTotals() != null) {
			view.setCash(overview.getTotals().getCasa());
			view.setInvestments(overview.getTotals().getInvestment());
			view.setLiabilities(overview.getTotals().getLiability());
			view.setNetWorth(overview.getTotals().getNetWorth());
		}
		BigDecimal limit = BigDecimal.ZERO;
		BigDecimal used = BigDecimal.ZERO;
		BigDecimal billed = BigDecimal.ZERO;
		String due = null;
		if (overview != null && overview.getBanks() != null) {
			for (BankDto bank : overview.getBanks()) {
				for (AccountDto account : bank.getAccounts() == null ? List.<AccountDto>of() : bank.getAccounts()) {
					if (!CARD_SUBTYPE.equals(account.getSubtypeCode())) {
						continue;
					}
					limit = limit.add(orZero(account.getCreditLimit()));
					used = used.add(orZero(account.getBalance()).max(BigDecimal.ZERO));
					if (orZero(account.getBilledAmount()).signum() > 0) {
						billed = billed.add(account.getBilledAmount());
						if (account.getNextDueOn() != null && (due == null || account.getNextDueOn().compareTo(due) < 0)) {
							due = account.getNextDueOn();
						}
					}
				}
			}
		}
		view.setCardLimit(limit);
		view.setCardUsed(used);
		view.setCardBilled(billed);
		view.setNextCardDue(due);
		if (investments != null) {
			view.setHoldingsValue(investments.getCurrentValue());
			view.setHoldingsGain(investments.getGain());
			HoldingDto largest = null;
			for (HoldingDto holding : investments.getHoldings() == null ? List.<HoldingDto>of() : investments.getHoldings()) {
				if (RUPEES.equals(holding.getCurrency()) && holding.getCurrentValue() != null && (largest == null || holding.getCurrentValue().compareTo(largest.getCurrentValue()) > 0)) {
					largest = holding;
				}
			}
			if (largest != null && orZero(investments.getCurrentValue()).signum() > 0) {
				view.setLargestHolding(blank(largest.getSymbol()) ? largest.getName() : largest.getSymbol());
				view.setLargestHoldingShare(largest.getCurrentValue().multiply(BigDecimal.valueOf(100)).divide(investments.getCurrentValue(), 1, RoundingMode.HALF_UP));
			}
		}
		if (people != null && people.getTotals() != null) {
			view.setOwedToYou(people.getTotals().getOwed());
			view.setOverduePeople(people.getTotals().getOverdue());
		}
	}

	// What the agent is sent and what is kept with the plan: totals, group totals, the findings and the spending by payee of the last 90 days. No account, holding, own name or person's name (people are one line).
	static ObjectNode facts(LifeViewDto view, List<LifeEngine.Ledger> ledger) {
		ObjectNode facts = MAPPER.createObjectNode();
		facts.put("windowDays", LifeEngine.WINDOW_DAYS);
		facts.put("historyDays", view.getHistoryDays());
		facts.put("rateDays", view.getRateDays());
		put(facts, "income30", view.getIncome30());
		put(facts, "spending30", view.getSpending30());
		put(facts, "invested30", view.getInvested30());
		put(facts, "debtPaid30", view.getDebtPaid30());
		put(facts, "usualIncome", view.getUsualIncome());
		put(facts, "usualSpending", view.getUsualSpending());
		put(facts, "incomePerMonth", view.getIncomePerMonth());
		put(facts, "spendingPerMonth", view.getSpendingPerMonth());
		put(facts, "savingsRatePercent", view.getSavingsRate());
		put(facts, "keepGoalPerMonth", view.getKeepGoal());
		put(facts, "bankGapToThreeMonths", view.getEmergencyGap());
		put(facts, "bankBalanceMonths", view.getCashMonths());
		put(facts, "bankBalance", view.getCash());
		put(facts, "investments", view.getInvestments());
		put(facts, "debts", view.getLiabilities());
		put(facts, "netWorth", view.getNetWorth());
		put(facts, "owedToYou", view.getOwedToYou());
		put(facts, "cardBillToPay", view.getCardBilled());
		put(facts, "cardOwed", view.getCardUsed());
		put(facts, "cardLimit", view.getCardLimit());
		ArrayNode groups = facts.putArray("groups");
		for (LifeGroupDto group : view.getGroups()) {
			ObjectNode item = groups.addObject();
			item.put("label", group.getLabel());
			item.put("type", group.getType());
			put(item, "last30", group.getLast30());
			put(item, "usual", group.getUsual());
			put(item, "sharePercent", group.getShare());
			item.put("aboveUsual", group.isHigh());
		}
		ArrayNode payees = facts.putArray("payees");
		for (LifeEngine.Ledger line : ledger) {
			ObjectNode item = payees.addObject();
			item.put("payee", line.payee());
			item.put("group", line.group());
			item.put("count", line.count());
			put(item, "last30", line.last30());
			put(item, "last90", line.last90());
			item.put("lastDay", line.lastDay());
		}
		ArrayNode findings = facts.putArray("findings");
		for (LifeFindingDto finding : view.getFindings()) {
			ObjectNode item = findings.addObject();
			item.put("id", finding.getId());
			item.put("level", finding.getLevel());
			item.put("title", finding.getTitle());
			item.put("detail", finding.getDetail());
			put(item, "amount", finding.getAmount());
		}
		return facts;
	}

	private static void put(ObjectNode node, String name, BigDecimal value) {
		if (value == null) {
			node.putNull(name);
		} else {
			node.put(name, value);
		}
	}

	// Runs behind the request: one agent call, the answer checked against the findings it was asked from, then saved. A refusal or an unusable answer is saved as failed with a plain note.
	void make(String id, String baseUrl, String secret, ObjectNode facts, List<LifeFindingDto> findings) {
		try {
			JsonNode answer = agent.lifePlan(baseUrl, secret, facts);
			String plan = checked(answer, findings);
			if (plan == null) {
				lifeDao.finish(id, WealthServiceConstants.LIFE_STATUS_FAILED, null, answer.path("model").asText(""), NOTE_UNREADABLE);
			} else {
				lifeDao.finish(id, WealthServiceConstants.LIFE_STATUS_READY, plan, cut(answer.path("model").asText(""), 120), null);
			}
		} catch (AgentFailure failure) {
			LOGGER.warn("The AI agent did not make an AI Life plan: " + failure.getCode());
			lifeDao.finish(id, WealthServiceConstants.LIFE_STATUS_FAILED, null, "",
					"AI_DEFERRED".equals(failure.getCode()) ? NOTE_BUSY : "BAD_ANSWER".equals(failure.getCode()) ? NOTE_UNREADABLE : "The AI agent could not answer (" + failure.getCode() + "). Ask again.");
		} catch (RuntimeException e) {
			LOGGER.warn("An AI Life plan could not be saved (" + e.getClass().getSimpleName() + ")");
			try {
				lifeDao.finish(id, WealthServiceConstants.LIFE_STATUS_FAILED, null, "", NOTE_STOPPED);
			} catch (RuntimeException ignored) {
				// the plan expires by itself
			}
		}
	}

	// The agent's answer as it is stored: a summary and steps. A step is kept only when it names a finding it was asked about, once; its title and amount are copied from that finding, never taken from the AI.
	static String checked(JsonNode answer, List<LifeFindingDto> findings) {
		String summary = clean(answer.path("summary").asText(""), WealthServiceConstants.LIFE_PLAN_SUMMARY_MAX_LENGTH);
		if (summary.isEmpty()) {
			return null;
		}
		ObjectNode plan = MAPPER.createObjectNode();
		plan.put("summary", summary);
		ArrayNode steps = plan.putArray("steps");
		Set<String> used = new HashSet<>();
		for (JsonNode step : answer.path("steps")) {
			String findingId = step.path("finding").asText("");
			LifeFindingDto finding = findings.stream().filter(item -> item.getId().equals(findingId)).findFirst().orElse(null);
			String action = clean(step.path("action").asText(""), WealthServiceConstants.LIFE_PLAN_TEXT_MAX_LENGTH);
			if (finding == null || action.isEmpty() || !used.add(findingId) || steps.size() >= WealthServiceConstants.LIFE_PLAN_STEPS_MAX) {
				continue;
			}
			ObjectNode item = steps.addObject();
			item.put("findingId", findingId);
			item.put("title", finding.getTitle());
			put(item, "amount", finding.getAmount());
			item.put("action", action);
			item.put("why", clean(step.path("why").asText(""), WealthServiceConstants.LIFE_PLAN_TEXT_MAX_LENGTH));
		}
		ArrayNode insights = plan.putArray("insights");
		for (JsonNode insight : answer.path("insights")) {
			String title = clean(insight.path("title").asText(""), WealthServiceConstants.LIFE_PLAN_TITLE_MAX_LENGTH);
			String detail = clean(insight.path("detail").asText(""), WealthServiceConstants.LIFE_PLAN_TEXT_MAX_LENGTH);
			if (!title.isEmpty() && !detail.isEmpty() && insights.size() < WealthServiceConstants.LIFE_INSIGHTS_MAX) {
				ObjectNode item = insights.addObject();
				item.put("title", title);
				item.put("detail", detail);
			}
		}
		return plan.toString();
	}

	private static LifePlanDto planOf(WealthLifePlanEntity row) {
		LifePlanDto plan = new LifePlanDto();
		if (row == null) {
			plan.setStatus(WealthServiceConstants.LIFE_STATUS_NONE);
			return plan;
		}
		plan.setStatus(row.getStatus());
		plan.setRequestedAt(row.getRequestedAt());
		plan.setMadeAt(row.getMadeAt());
		plan.setModel(row.getModel());
		plan.setNote(row.getNote());
		if (!WealthServiceConstants.LIFE_STATUS_READY.equals(row.getStatus()) || blank(row.getPlan())) {
			return plan;
		}
		try {
			JsonNode stored = MAPPER.readTree(row.getPlan());
			plan.setSummary(stored.path("summary").asText(""));
			for (JsonNode step : stored.path("steps")) {
				LifeStepDto dto = new LifeStepDto();
				dto.setFindingId(step.path("findingId").asText(""));
				dto.setTitle(step.path("title").asText(""));
				dto.setAction(step.path("action").asText(""));
				dto.setWhy(step.path("why").asText(""));
				dto.setAmount(step.path("amount").isNumber() ? step.path("amount").decimalValue() : null);
				plan.getSteps().add(dto);
			}
			for (JsonNode insight : stored.path("insights")) {
				LifeInsightDto dto = new LifeInsightDto();
				dto.setTitle(insight.path("title").asText(""));
				dto.setDetail(insight.path("detail").asText(""));
				plan.getInsights().add(dto);
			}
		} catch (JsonProcessingException e) {
			plan.setStatus(WealthServiceConstants.LIFE_STATUS_FAILED);
			plan.setNote(NOTE_UNREADABLE);
		}
		return plan;
	}

	private static String clean(String value, int max) {
		String text = value == null ? "" : value.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
		return cut(text, max);
	}

	private static String cut(String text, int max) {
		return text.length() > max ? text.substring(0, max) : text;
	}

	private static BigDecimal orZero(BigDecimal value) {
		return value == null ? BigDecimal.ZERO : value;
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
	}
}

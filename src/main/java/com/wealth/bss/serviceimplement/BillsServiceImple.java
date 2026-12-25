package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.config.CardCycle;
import com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao;
import com.wealth.bss.common.model.dao.IfWealthBillDao;
import com.wealth.bss.common.model.dao.IfWealthTransactionDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthBillCandidateEntity;
import com.wealth.bss.common.model.entity.WealthBillOccurrenceEntity;
import com.wealth.bss.common.model.entity.WealthSubscriptionEntity;
import com.wealth.bss.common.model.entity.WealthSubscriptionSuggestionEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.fasterxml.jackson.core.type.TypeReference;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfBillsService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.bills.AlertCandidateDto;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.bills.AlertConfirmRequestDto;
import com.wealth.common.model.dto.bills.AlertDto;
import com.wealth.common.model.dto.bills.AlertsDto;
import com.wealth.common.model.dto.bills.SubscriptionDto;
import com.wealth.common.model.dto.bills.SubscriptionLinkRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionPaymentsDto;
import com.wealth.common.model.dto.bills.SubscriptionRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionStatusRequestDto;
import com.wealth.common.model.dto.bills.SubscriptionSuggestionDto;
import com.wealth.common.model.dto.bills.SubscriptionsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class BillsServiceImple implements IfBillsService {

	private static final KarthiLogger LOGGER = new KarthiLogger(BillsServiceImple.class);

	private static final Pattern ID_SHAPE = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
	private static final BigDecimal PLACEHOLDER_AMOUNT = new BigDecimal("0.01");

	private final IfWealthBillDao billDao;
	private final IfWealthAccountDao accountDao;
	private final IfWealthTransactionDao transactionDao;
	private final IfWealthAccountBalanceDao balanceDao;
	private final IfNexusReadService nexusReadService;
	private final Clock clock;

	@Autowired
	public BillsServiceImple(IfWealthBillDao billDao, IfWealthAccountDao accountDao, IfWealthTransactionDao transactionDao, IfWealthAccountBalanceDao balanceDao, IfNexusReadService nexusReadService) {
		this(billDao, accountDao, transactionDao, balanceDao, nexusReadService, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	BillsServiceImple(IfWealthBillDao billDao, IfWealthAccountDao accountDao, IfWealthTransactionDao transactionDao, IfWealthAccountBalanceDao balanceDao, IfNexusReadService nexusReadService,
			Clock clock) {
		this.nexusReadService = nexusReadService;
		this.balanceDao = balanceDao;
		this.billDao = billDao;
		this.accountDao = accountDao;
		this.transactionDao = transactionDao;
		this.clock = clock;
	}

	// ---- Alerts ----

	@Override
	public AlertsDto alerts() {
		// Not built on every call (it reads and writes about twenty times): kept for hours, one copy a day, and dropped when the accounts, transactions or subscriptions change (rules 10).
		return nexusReadService.remember(WealthServiceConstants.NEXUS_READ_ALERTS, LocalDate.now(clock).toString(), Duration.ofHours(WealthServiceConstants.NEXUS_MEMO_ALERTS_INTEREST_HOURS),
				new TypeReference<AlertsDto>() {
				}, this::buildAlerts);
	}

	private AlertsDto buildAlerts() {
		String methodName = "alerts";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		LocalDate today = LocalDate.now(clock);
		LocalDate last = today.plusDays(WealthServiceConstants.BILL_ALERT_DAYS);
		Map<String, WealthAccountEntity> accounts = accountsOf(userId);
		// a card's billed amount is what is left after the payments since it was set (the card page shows the same), not the amount as it was saved
		for (WealthAccountEntity account : accounts.values()) {
			CardCycle.Amounts rolled = AccountsServiceImple.rolledAmounts(accountDao, account, today);
			if (rolled != null) {
				account.setBilledAmount(rolled.billed());
				account.setUnbilledAmount(rolled.unbilled());
			}
		}
		Map<String, WealthSubscriptionEntity> subscriptions = new HashMap<>();
		for (WealthSubscriptionEntity subscription : billDao.findSubscriptions(userId)) {
			subscriptions.put(subscription.getId(), subscription);
		}
		Map<String, BigDecimal> owed = owedBy(userId);
		makeWaitingPayments(userId, today, last, accounts, subscriptions, owed);
		AlertsDto result = new AlertsDto();
		result.setWindowDays(WealthServiceConstants.BILL_ALERT_DAYS);
		for (WealthBillOccurrenceEntity waiting : billDao.findOpenOccurrences(userId, last.toString())) {
			if (WealthServiceConstants.BILL_KIND_CARD.equals(waiting.getKind()) && !owes(accounts.get(waiting.getAccountId()), owed)) {
				continue;
			}
			// a card's total due (a subscription with no fixed amount on a card) is gone once the card's billed amount is paid
			if (isCardTotalDue(waiting, accounts) && !owes(accounts.get(waiting.getAccountId()), owed)) {
				settleCardTotalDue(userId, waiting, subscriptions);
				continue;
			}
			List<WealthBillCandidateEntity> found = candidatesOf(userId, waiting, today, accounts, subscriptions);
			if (found.size() == 1 && link(userId, waiting, found.get(0).getTransactionId(), found.get(0).getAmount(), subscriptions)) {
				result.setLinked(result.getLinked() + 1);
			} else {
				result.getItems().add(alertOf(waiting, found, today, accounts));
			}
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | alerts=" + result.getItems().size() + " linked=" + result.getLinked());
		return result;
	}

	@Override
	public AlertsDto confirm(AlertConfirmRequestDto request) {
		String methodName = "confirm";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || request.getAlertId() == null || !ID_SHAPE.matcher(request.getAlertId()).matches() || request.getTransactionId() == null
				|| !ID_SHAPE.matcher(request.getTransactionId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		WealthBillOccurrenceEntity waiting = billDao.findOccurrence(userId, request.getAlertId());
		if (waiting == null) {
			throw new KarthiException(BaseError.BILL_ALERT_NOT_FOUND);
		}
		List<WealthTransactionEntity> found = transactionDao.findByIds(userId, List.of(request.getTransactionId()));
		if (found.isEmpty()) {
			throw new KarthiException(BaseError.TRANSACTION_INVALID);
		}
		Map<String, WealthSubscriptionEntity> subscriptions = new HashMap<>();
		for (WealthSubscriptionEntity subscription : billDao.findSubscriptions(userId)) {
			subscriptions.put(subscription.getId(), subscription);
		}
		if (!link(userId, waiting, found.get(0).getId(), found.get(0).getAmount(), subscriptions)) {
			throw new KarthiException(BaseError.BILL_ALERT_NOT_FOUND);
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ALERTS, userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return alerts();
	}

	// The cards and loans with a payment due day, and the subscriptions with a next date and an amount, whose date is within the window: one waiting payment each (already there is fine).
	private void makeWaitingPayments(String userId, LocalDate today, LocalDate last, Map<String, WealthAccountEntity> accounts, Map<String, WealthSubscriptionEntity> subscriptions, Map<String, BigDecimal> owed) {
		Map<String, String> categories = new HashMap<>();
		accountDao.findAllSubtypes().forEach(subtype -> categories.put(subtype.getCode(), subtype.getCategory()));
		for (WealthAccountEntity account : accounts.values()) {
			if (!WealthServiceConstants.ACCOUNT_ACTIVE.equals(account.getStatus()) || !WealthServiceConstants.CATEGORY_LIABILITY.equals(categories.get(account.getSubtypeCode()))) {
				continue;
			}
			String due = AccountsServiceImple.nextOccurrence(account.getDueDay(), today);
			if (due != null && !LocalDate.parse(due).isAfter(last) && owes(account, owed)) {
				String obligation = billDao.ensureCardObligation(userId, account.getId(), account.getAccountName());
				BigDecimal billed = account.getBilledAmount();
				billDao.ensureOccurrence(userId, obligation, due, billed != null && billed.signum() > 0 ? billed : PLACEHOLDER_AMOUNT);
			}
		}
		for (WealthSubscriptionEntity subscription : subscriptions.values()) {
			if (!"active".equals(subscription.getStatus()) || subscription.getNextDueDate() == null || LocalDate.parse(subscription.getNextDueDate()).isAfter(last)) {
				continue;
			}
			String obligation = subscription.getObligationId() != null ? subscription.getObligationId()
					: billDao.findObligationId(userId, "mandate:" + subscription.getProviderKey() + ":" + subscription.getMandateKey());
			if (obligation != null) {
				// a variable amount (none saved) waits with the placeholder and shows no amount
				BigDecimal expected = subscription.getAmount() != null && subscription.getAmount().signum() > 0 ? subscription.getAmount() : PLACEHOLDER_AMOUNT;
				billDao.ensureOccurrence(userId, obligation, subscription.getNextDueDate(), expected);
			}
		}
	}

	// A card: transfers on it that say payment since its bill date. A subscription: money out around its date for its amount or with its name in the text.
	private List<WealthBillCandidateEntity> candidatesOf(String userId, WealthBillOccurrenceEntity waiting, LocalDate today, Map<String, WealthAccountEntity> accounts,
			Map<String, WealthSubscriptionEntity> subscriptions) {
		LocalDate due = LocalDate.parse(waiting.getDueDate());
		if (WealthServiceConstants.BILL_KIND_SUBSCRIPTION.equals(waiting.getKind())) {
			WealthSubscriptionEntity subscription = subscriptions.get(waiting.getSubscriptionId());
			if (subscription == null || subscription.getAmount() == null) {
				return List.of();
			}
			LocalDate to = today.isAfter(due) ? today : due;
			return billDao.findSubscriptionPayments(userId, subscription.getSourceAccountId(), due.minusDays(WealthServiceConstants.BILL_ALERT_DAYS).toString(), to.toString(), subscription.getAmount(),
					subscription.getProviderName(), subscription.getId());
		}
		WealthAccountEntity account = accounts.get(waiting.getAccountId());
		if (account == null) {
			return List.of();
		}
		return billDao.findCardPayments(userId, account.getId(), billDateBefore(account.getBillDay(), due).toString());
	}

	// The last bill date before the due date; a month back when the bill day is not set.
	static LocalDate billDateBefore(Integer billDay, LocalDate due) {
		if (billDay == null || billDay < 1 || billDay > 31) {
			return due.minusDays(WealthServiceConstants.BILL_CARD_LOOKBACK_DAYS);
		}
		LocalDate here = due.withDayOfMonth(Math.min(billDay, due.lengthOfMonth()));
		if (here.isBefore(due)) {
			return here;
		}
		LocalDate before = due.withDayOfMonth(1).minusMonths(1);
		return before.withDayOfMonth(Math.min(billDay, before.lengthOfMonth()));
	}

	// Marks the payment paid with its transaction and, for a subscription whose date is still the one that was due, moves the next payment date one period on.
	private boolean link(String userId, WealthBillOccurrenceEntity waiting, String transactionId, BigDecimal amount, Map<String, WealthSubscriptionEntity> subscriptions) {
		if (!billDao.markPaid(userId, waiting.getId(), transactionId, amount)) {
			return false;
		}
		advanceSubscription(userId, waiting, waiting.getSubscriptionId() == null ? null : subscriptions.get(waiting.getSubscriptionId()));
		return true;
	}

	// A card's total due whose billed amount is already paid: the payment is closed and the next payment date moves one period on.
	private void settleCardTotalDue(String userId, WealthBillOccurrenceEntity waiting, Map<String, WealthSubscriptionEntity> subscriptions) {
		if (billDao.skipOccurrence(userId, waiting.getId())) {
			advanceSubscription(userId, waiting, waiting.getSubscriptionId() == null ? null : subscriptions.get(waiting.getSubscriptionId()));
		}
	}

	private void advanceSubscription(String userId, WealthBillOccurrenceEntity waiting, WealthSubscriptionEntity subscription) {
		if (subscription != null && waiting.getDueDate().equals(subscription.getNextDueDate())) {
			LocalDate next = nextDate(LocalDate.parse(waiting.getDueDate()), subscription.getFrequency());
			if (next != null) {
				billDao.advanceSubscription(userId, subscription.getId(), next.toString());
				subscription.setNextDueDate(next.toString());
			}
		}
	}

	// One period after a date; null for a frequency that has no period.
	static LocalDate nextDate(LocalDate from, String frequency) {
		if (frequency == null) {
			return null;
		}
		return switch (frequency) {
		case "weekly" -> from.plusWeeks(1);
		case "monthly" -> from.plusMonths(1);
		case "quarterly" -> from.plusMonths(3);
		case "half_yearly" -> from.plusMonths(6);
		case "yearly" -> from.plusYears(1);
		default -> null;
		};
	}

	private AlertDto alertOf(WealthBillOccurrenceEntity waiting, List<WealthBillCandidateEntity> found, LocalDate today, Map<String, WealthAccountEntity> accounts) {
		AlertDto dto = new AlertDto();
		dto.setId(waiting.getId());
		dto.setKind(waiting.getKind());
		dto.setTitle(waiting.getTitle());
		dto.setAccountId(waiting.getAccountId());
		dto.setAccount(waiting.getAccount());
		dto.setSubscriptionId(waiting.getSubscriptionId());
		dto.setDueOn(waiting.getDueDate());
		dto.setDaysLeft((int) ChronoUnit.DAYS.between(today, LocalDate.parse(waiting.getDueDate())));
		// A subscription shows what it costs; a card payment, and a subscription with no fixed amount (a card's total due), shows the billed amount of the account.
		boolean fixed = WealthServiceConstants.BILL_KIND_SUBSCRIPTION.equals(waiting.getKind()) && waiting.getExpectedAmount() != null && waiting.getExpectedAmount().compareTo(PLACEHOLDER_AMOUNT) > 0;
		if (fixed) {
			dto.setAmount(waiting.getExpectedAmount());
		} else {
			WealthAccountEntity account = accounts.get(waiting.getAccountId());
			dto.setAmount(account != null && account.getBilledAmount() != null && account.getBilledAmount().signum() > 0 ? account.getBilledAmount() : null);
		}
		dto.setState(found.isEmpty() ? WealthServiceConstants.BILL_STATE_OPEN : WealthServiceConstants.BILL_STATE_CHECK);
		for (WealthBillCandidateEntity candidate : found) {
			AlertCandidateDto item = new AlertCandidateDto();
			item.setTransactionId(candidate.getTransactionId());
			item.setDay(candidate.getDay());
			item.setDescription(candidate.getDescription());
			item.setAmount(candidate.getAmount());
			item.setAccount(candidate.getAccount());
			dto.getCandidates().add(item);
		}
		return dto;
	}

	// What each of the user's accounts owes on its newest saved balance (a card or loan: a positive balance is owed).
	private Map<String, BigDecimal> owedBy(String userId) {
		PaginationDto owner = new PaginationDto();
		owner.setUserId(userId);
		Map<String, BigDecimal> owed = new HashMap<>();
		for (WealthAccountBalanceEntity row : balanceDao.findLatestByUser(owner)) {
			owed.put(row.getAccountId(), row.getBalance());
		}
		return owed;
	}

	private static boolean isCardTotalDue(WealthBillOccurrenceEntity waiting, Map<String, WealthAccountEntity> accounts) {
		WealthAccountEntity account = accounts.get(waiting.getAccountId());
		return WealthServiceConstants.BILL_KIND_SUBSCRIPTION.equals(waiting.getKind()) && waiting.getExpectedAmount() != null && waiting.getExpectedAmount().compareTo(PLACEHOLDER_AMOUNT) <= 0
				&& account != null && WealthServiceConstants.SUBTYPE_CREDIT_CARD.equals(account.getSubtypeCode()) && account.getBilledAmount() != null;
	}

	// A card has something to pay when its billed amount is at least a rupee (less is rounding left after a payment); with no billed amount saved, when it owes on its balance. A card that owes nothing makes no alert.
	private static boolean owes(WealthAccountEntity account, Map<String, BigDecimal> owed) {
		if (account == null) {
			return false;
		}
		BigDecimal billed = account.getBilledAmount();
		if (billed != null) {
			return billed.compareTo(BigDecimal.ONE) >= 0;
		}
		BigDecimal balance = owed.get(account.getId());
		return balance != null && balance.signum() > 0;
	}

	private Map<String, WealthAccountEntity> accountsOf(String userId) {
		PaginationDto owner = new PaginationDto();
		owner.setUserId(userId);
		Map<String, WealthAccountEntity> accounts = new HashMap<>();
		for (WealthAccountEntity account : accountDao.findByUser(owner)) {
			accounts.put(account.getId(), account);
		}
		return accounts;
	}

	// ---- Subscriptions ----

	@Override
	public AlertsDto skip(IdRequestDto request) {
		String methodName = "skip";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		WealthBillOccurrenceEntity waiting = billDao.findOccurrence(userId, request.getId());
		if (waiting == null || !billDao.skipOccurrence(userId, waiting.getId())) {
			throw new KarthiException(BaseError.BILL_ALERT_NOT_FOUND);
		}
		// a subscription whose next date is the skipped one moves on, as it does when a payment is linked
		WealthSubscriptionEntity subscription = waiting.getSubscriptionId() == null ? null : billDao.findSubscription(userId, waiting.getSubscriptionId());
		if (subscription != null && waiting.getDueDate().equals(subscription.getNextDueDate())) {
			LocalDate next = nextDate(LocalDate.parse(waiting.getDueDate()), subscription.getFrequency());
			if (next != null) {
				billDao.advanceSubscription(userId, subscription.getId(), next.toString());
			}
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ALERTS, userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return alerts();
	}

	@Override
	public SubscriptionsDto subscriptions() {
		// the alerts are worked out first (kept for hours), so a card's paid total due has moved on before the dates are listed
		alerts();
		String userId = RequestHeaderUtil.getUserId();
		LocalDate today = LocalDate.now(clock);
		SubscriptionsDto result = new SubscriptionsDto();
		List<String> known = new ArrayList<>();
		for (WealthSubscriptionEntity row : billDao.findSubscriptions(userId)) {
			known.add(row.getProviderName().trim().toLowerCase(Locale.ROOT));
			SubscriptionDto dto = new SubscriptionDto();
			dto.setId(row.getId());
			dto.setName(row.getProviderName());
			dto.setAmount(row.getAmount());
			dto.setFrequency(row.getFrequency());
			dto.setStatus(row.getStatus());
			dto.setNextDueOn(row.getNextDueDate());
			dto.setAccountId(row.getSourceAccountId());
			dto.setAccount(row.getAccount());
			result.getSubscriptions().add(dto);
		}
		for (WealthSubscriptionSuggestionEntity row : billDao.findSuggestions(userId, today.minusMonths(WealthServiceConstants.BILL_SUGGEST_MONTHS).toString(),
				today.minusDays(WealthServiceConstants.BILL_SUGGEST_RECENT_DAYS).toString())) {
			if (known.contains(row.getName().trim().toLowerCase(Locale.ROOT))) {
				continue;
			}
			LocalDate next = LocalDate.parse(row.getLastOn()).plusMonths(1);
			while (next.isBefore(today)) {
				next = next.plusMonths(1);
			}
			SubscriptionSuggestionDto dto = new SubscriptionSuggestionDto();
			dto.setName(row.getName());
			dto.setAmount(row.getAmount());
			dto.setFrequency("monthly");
			dto.setLastOn(row.getLastOn());
			dto.setCount(row.getCount());
			dto.setAccountId(row.getAccountId());
			dto.setAccount(row.getAccount());
			dto.setNextDueOn(next.toString());
			result.getSuggestions().add(dto);
		}
		return result;
	}

	@Override
	public SubscriptionsDto saveSubscription(SubscriptionRequestDto request) {
		String methodName = "saveSubscription";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		LocalDate today = LocalDate.now(clock);
		String name = request.getName() == null ? "" : request.getName().replaceAll("[\\u0000-\\u001f]", " ").trim();
		String key = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
		BigDecimal amount = request.getAmount();
		LocalDate next = dayOf(request.getNextDueOn());
		// no amount: allowed only on a credit card account, whose billed amount is then the amount of the payment
		boolean fromCard = amount == null || amount.signum() <= 0;
		if (name.isEmpty() || name.length() > WealthServiceConstants.BILL_NAME_MAX_LENGTH || key.isEmpty() || (!fromCard && amount.doubleValue() > WealthServiceConstants.BILL_AMOUNT_MAX) || !WealthServiceConstants.BILL_FREQUENCIES.contains(request.getFrequency()) || next == null
				|| next.isAfter(today.plusDays(WealthServiceConstants.BILL_START_AHEAD_DAYS)) || next.isBefore(today.minusYears(1))) {
			throw new KarthiException(BaseError.BILL_SUBSCRIPTION_INVALID);
		}
		String accountId = request.getAccountId() == null || request.getAccountId().isBlank() ? null : request.getAccountId().trim();
		if (accountId != null) {
			PaginationDto lookup = new PaginationDto();
			lookup.setUserId(userId);
			lookup.setId(accountId);
			WealthAccountEntity chosen = ID_SHAPE.matcher(accountId).matches() ? accountDao.findById(lookup) : null;
			if (chosen == null || (fromCard && !WealthServiceConstants.SUBTYPE_CREDIT_CARD.equals(chosen.getSubtypeCode()))) {
				throw new KarthiException(BaseError.BILL_SUBSCRIPTION_INVALID);
			}
		} else if (fromCard) {
			throw new KarthiException(BaseError.BILL_SUBSCRIPTION_INVALID);
		}
		WealthSubscriptionEntity entity = new WealthSubscriptionEntity();
		entity.setUserId(userId);
		entity.setProviderKey(key);
		entity.setProviderName(name);
		entity.setMandateKey("manual-" + key);
		entity.setAmount(fromCard ? null : amount.setScale(2, RoundingMode.HALF_UP));
		entity.setFrequency(request.getFrequency());
		entity.setSourceAccountId(accountId);
		entity.setNextDueDate(next.toString());
		if (request.getId() == null || request.getId().isBlank()) {
			if (billDao.insertSubscription(entity) == null) {
				throw new KarthiException(BaseError.BILL_SUBSCRIPTION_EXISTS);
			}
		} else {
			WealthSubscriptionEntity existing = ID_SHAPE.matcher(request.getId()).matches() ? billDao.findSubscription(userId, request.getId()) : null;
			if (existing == null) {
				throw new KarthiException(BaseError.BILL_SUBSCRIPTION_NOT_FOUND);
			}
			entity.setId(request.getId());
			if (!billDao.updateSubscription(entity)) {
				throw new KarthiException(BaseError.BILL_SUBSCRIPTION_NOT_FOUND);
			}
			// the owner moved the next date: payments still waiting for an earlier date have been dealt with, so they are closed rather than left as overdue alerts
			if (existing.getObligationId() != null && !next.toString().equals(existing.getNextDueDate())) {
				billDao.skipWaitingBefore(userId, existing.getObligationId(), next.toString());
			}
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ALERTS, RequestHeaderUtil.getUserId());
		return subscriptions();
	}

	@Override
	public SubscriptionsDto setSubscriptionStatus(SubscriptionStatusRequestDto request) {
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches() || !WealthServiceConstants.BILL_STATUSES.contains(request.getStatus())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (!billDao.setSubscriptionStatus(RequestHeaderUtil.getUserId(), request.getId(), request.getStatus())) {
			throw new KarthiException(BaseError.BILL_SUBSCRIPTION_NOT_FOUND);
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ALERTS, RequestHeaderUtil.getUserId());
		return subscriptions();
	}

	@Override
	public SubscriptionPaymentsDto subscriptionPayments(IdRequestDto request) {
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		WealthSubscriptionEntity subscription = billDao.findSubscription(userId, request.getId());
		if (subscription == null) {
			throw new KarthiException(BaseError.BILL_SUBSCRIPTION_NOT_FOUND);
		}
		SubscriptionPaymentsDto result = new SubscriptionPaymentsDto();
		String from = LocalDate.now(clock).minusDays(WealthServiceConstants.BILL_LINK_LOOKBACK_DAYS).toString();
		LocalDate due = "monthly".equals(subscription.getFrequency()) ? dayOf(subscription.getNextDueDate()) : null;
		for (WealthBillCandidateEntity candidate : billDao.findRecentPayments(userId, from, subscription.getAmount(), obligationOf(userId, subscription))) {
			// a monthly bill takes only payments within the buffer days either side of its date
			LocalDate paidOn = dayOf(candidate.getDay());
			if (due != null && (paidOn == null || Math.abs(ChronoUnit.DAYS.between(due, paidOn)) > WealthServiceConstants.BILL_MONTHLY_LINK_BUFFER_DAYS)) {
				continue;
			}
			AlertCandidateDto item = new AlertCandidateDto();
			item.setTransactionId(candidate.getTransactionId());
			item.setDay(candidate.getDay());
			item.setDescription(candidate.getDescription());
			item.setAmount(candidate.getAmount());
			item.setAccount(candidate.getAccount());
			item.setLinkedOn(candidate.getLinkedOn());
			result.getPayments().add(item);
		}
		return result;
	}

	// Makes the waiting payment for the next date when the alert window has not reached it yet, then links the transaction as for an alert: paid, and the next date moves one period on.
	@Override
	public SubscriptionsDto linkSubscriptionPayment(SubscriptionLinkRequestDto request) {
		String methodName = "linkSubscriptionPayment";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches() || request.getTransactionId() == null || !ID_SHAPE.matcher(request.getTransactionId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		WealthSubscriptionEntity subscription = billDao.findSubscription(userId, request.getId());
		if (subscription == null || subscription.getNextDueDate() == null) {
			throw new KarthiException(BaseError.BILL_SUBSCRIPTION_NOT_FOUND);
		}
		List<WealthTransactionEntity> found = transactionDao.findByIds(userId, List.of(request.getTransactionId()));
		if (found.isEmpty()) {
			throw new KarthiException(BaseError.TRANSACTION_INVALID);
		}
		String obligation = obligationOf(userId, subscription);
		if (obligation == null) {
			throw new KarthiException(BaseError.BILL_SUBSCRIPTION_NOT_FOUND);
		}
		BigDecimal expected = subscription.getAmount() != null && subscription.getAmount().signum() > 0 ? subscription.getAmount() : PLACEHOLDER_AMOUNT;
		billDao.ensureOccurrence(userId, obligation, subscription.getNextDueDate(), expected);
		// the next date can stand on a bill already closed; the user's choice opens it again and the date moves on
		if ("active".equals(subscription.getStatus())) {
			billDao.reopenOccurrence(userId, obligation, subscription.getNextDueDate());
		}
		WealthBillOccurrenceEntity waiting = null;
		for (WealthBillOccurrenceEntity row : billDao.findOpenOccurrences(userId, subscription.getNextDueDate())) {
			if (subscription.getId().equals(row.getSubscriptionId()) && subscription.getNextDueDate().equals(row.getDueDate())) {
				waiting = row;
				break;
			}
		}
		Map<String, WealthSubscriptionEntity> subscriptions = new HashMap<>();
		subscriptions.put(subscription.getId(), subscription);
		if (waiting != null) {
			// a payment already linked to another bill of this subscription is moved here
			billDao.releasePayment(userId, obligation, found.get(0).getId());
		}
		if (waiting == null || !link(userId, waiting, found.get(0).getId(), found.get(0).getAmount(), subscriptions)) {
			throw new KarthiException(BaseError.BILL_SUBSCRIPTION_NOT_FOUND);
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ALERTS, userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return subscriptions();
	}

	@Override
	public SubscriptionsDto skipSubscription(IdRequestDto request) {
		String methodName = "skipSubscription";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		WealthSubscriptionEntity subscription = billDao.findSubscription(userId, request.getId());
		LocalDate due = subscription == null || !"active".equals(subscription.getStatus()) ? null : dayOf(subscription.getNextDueDate());
		LocalDate next = due == null ? null : nextDate(due, subscription.getFrequency());
		if (next == null) {
			throw new KarthiException(BaseError.BILL_SUBSCRIPTION_NOT_FOUND);
		}
		String obligation = obligationOf(userId, subscription);
		if (obligation != null) {
			// the bill is kept as skipped, so an old notice for it cannot bring the date back; a paid one stays paid
			BigDecimal expected = subscription.getAmount() != null && subscription.getAmount().signum() > 0 ? subscription.getAmount() : PLACEHOLDER_AMOUNT;
			billDao.ensureOccurrence(userId, obligation, due.toString(), expected);
			billDao.skipWaitingBefore(userId, obligation, due.plusDays(1).toString());
		}
		billDao.advanceSubscription(userId, subscription.getId(), next.toString());
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ALERTS, userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return subscriptions();
	}

	private String obligationOf(String userId, WealthSubscriptionEntity subscription) {
		return subscription.getObligationId() != null ? subscription.getObligationId()
				: billDao.findObligationId(userId, "mandate:" + subscription.getProviderKey() + ":" + subscription.getMandateKey());
	}

	private static LocalDate dayOf(String text) {
		try {
			return text == null ? null : LocalDate.parse(text.trim());
		} catch (java.time.format.DateTimeParseException e) {
			return null;
		}
	}
}

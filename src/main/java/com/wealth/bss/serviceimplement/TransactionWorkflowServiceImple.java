package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthTransactionDao;
import com.wealth.bss.common.model.dao.IfWealthTransactionWorkflowDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.common.model.entity.WealthTransactionWorkflowEntity;
import com.wealth.bss.config.AiAgentClient;
import com.wealth.bss.config.AiAgentClient.AgentFailure;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfBankImportService;
import com.wealth.bss.serviceinterface.IfTransactionWorkflowService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.transaction.BankImportResultDto;
import com.wealth.common.model.dto.transaction.BankLineDto;
import com.wealth.common.model.dto.transaction.TransactionDto;
import com.wealth.common.model.dto.transaction.WorkflowDecisionRequestDto;
import com.wealth.common.model.dto.transaction.WorkflowJudgeDto;
import com.wealth.common.model.dto.transaction.WorkflowJudgeRequestDto;
import com.wealth.common.model.dto.transaction.WorkflowItemDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// One place that decides where a bank transaction goes: no doubt = the transactions table at once; a repeat = nowhere; a duplicate, fake or unsure line = the workflow table until the user
// decides. Nothing here writes an account balance (rules 1).
@Service
public class TransactionWorkflowServiceImple implements IfBankImportService, IfTransactionWorkflowService {

	private static final KarthiLogger LOGGER = new KarthiLogger(TransactionWorkflowServiceImple.class);
	private static final Pattern ID_SHAPE = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
	private static final Pattern DAY = Pattern.compile(WealthServiceConstants.DAY_PATTERN);

	private final IfWealthTransactionDao transactionDao;
	private final IfWealthTransactionWorkflowDao workflowDao;
	private final IfWealthAccountDao accountDao;
	private final IfWealthAccountBalanceDao balanceDao;
	private final IfNexusReadService nexusReadService;
	private final IfWealthConnectionDao connectionDao;
	private final SettingsCipher cipher;
	private final AiAgentClient agent;
	private static final ObjectMapper MAPPER = new ObjectMapper();

	// The import alone (no AI suggestions): for the services and tests that only import lines.
	TransactionWorkflowServiceImple(IfWealthTransactionDao transactionDao, IfWealthTransactionWorkflowDao workflowDao, IfWealthAccountDao accountDao, IfWealthAccountBalanceDao balanceDao,
			IfNexusReadService nexusReadService) {
		this(transactionDao, workflowDao, accountDao, balanceDao, nexusReadService, null, null, null);
	}

	@Autowired
	public TransactionWorkflowServiceImple(IfWealthTransactionDao transactionDao, IfWealthTransactionWorkflowDao workflowDao, IfWealthAccountDao accountDao, IfWealthAccountBalanceDao balanceDao,
			IfNexusReadService nexusReadService, IfWealthConnectionDao connectionDao, SettingsCipher cipher, AiAgentClient agent) {
		this.transactionDao = transactionDao;
		this.workflowDao = workflowDao;
		this.accountDao = accountDao;
		this.balanceDao = balanceDao;
		this.nexusReadService = nexusReadService;
		this.connectionDao = connectionDao;
		this.cipher = cipher;
		this.agent = agent;
	}

	// The AI agent's suggestion for one open line (the Review tab): is it the same payment as one of its candidates? Only the text, the amount, the day and the direction leave the server (never an account
	// number or a name). Nothing is changed or stored; the user decides. No agent, or an agent that is busy, gives a note and no verdict.
	@Override
	public WorkflowJudgeDto judge(WorkflowJudgeRequestDto request) {
		String userId = RequestHeaderUtil.getUserId();
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		WealthTransactionWorkflowEntity row = workflowDao.find(userId, request.getId());
		if (row == null || !WealthServiceConstants.WORKFLOW_OPEN.equals(row.getStatus())) {
			throw new KarthiException(BaseError.WORKFLOW_NOT_FOUND);
		}
		List<WealthTransactionEntity> candidates = transactionDao.findByIds(userId, ids(row.getCandidateIds()));
		if (candidates.isEmpty()) {
			throw new KarthiException(BaseError.WORKFLOW_DECISION_INVALID);
		}
		WorkflowJudgeDto out = new WorkflowJudgeDto();
		WealthConnectionEntity connection = connectionDao == null ? null : connectionDao.findAll().stream().filter(c -> WealthServiceConstants.AI_AGENT_PROVIDER.equals(c.getProvider()) && c.isEnabled() && !blank(c.getCredentialEnc()) && !blank(c.getBaseUrl()))
				.findFirst().orElse(null);
		if (connection == null) {
			out.setNote("The AI agent is not set up. Add it in Connections (provider ai-agent) and turn it on.");
			return out;
		}
		ObjectNode body = MAPPER.createObjectNode();
		ObjectNode line = body.putObject("line");
		line.put("description", cut(row.getDescription(), WealthServiceConstants.STATEMENT_DESCRIPTION_MAX_LENGTH));
		line.put("source", row.getSource() == null ? "" : row.getSource());
		line.put("amount", row.getAmount());
		line.put("day", row.getOccurredOn());
		line.put("direction", row.getDirection());
		line.put("reason", row.getReason() == null ? "" : row.getReason());
		ArrayNode list = body.putArray("candidates");
		for (WealthTransactionEntity candidate : candidates) {
			ObjectNode item = list.addObject();
			item.put("id", candidate.getId());
			item.put("description", cut(candidate.getDescription(), WealthServiceConstants.STATEMENT_DESCRIPTION_MAX_LENGTH));
			item.put("amount", candidate.getAmount());
			item.put("day", candidate.getOccurredOn());
			item.put("sameAccount", row.getAccountId() != null && row.getAccountId().equals(candidate.getAccountId()));
			item.put("category", candidate.getCategory() == null ? "" : candidate.getCategory());
		}
		try {
			JsonNode answer = agent.judgeMatch(connection.getBaseUrl(), cipher.decrypt(connection.getCredentialEnc()), body);
			out.setVerdict(answer.path("verdict").asText("unsure"));
			String suggested = answer.path("candidateId").isNull() ? null : answer.path("candidateId").asText(null);
			// a stored transaction that was not asked about is never suggested
			boolean known = suggested != null && candidates.stream().anyMatch(c -> suggested.equals(c.getId()));
			out.setCandidateId(known ? suggested : null);
			if (!known && "same".equals(out.getVerdict())) {
				out.setVerdict("unsure");
			}
			out.setReason(answer.path("reason").asText(""));
			out.setConfidence(answer.path("confidence").isNumber() ? answer.path("confidence").asInt() : null);
		} catch (AgentFailure failure) {
			LOGGER.warn("The AI agent could not judge a held line: " + failure.getCode());
			out.setNote("AI_DEFERRED".equals(failure.getCode()) ? "The AI is busy. Try again in a few seconds." : "The AI agent could not answer (" + failure.getCode() + "). Decide it yourself.");
		}
		return out;
	}

	@Override
	public BankImportResultDto importLines(String source, List<BankLineDto> lines) {
		String methodName = "importLines";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName + " | lines=" + lines.size());
		String userId = RequestHeaderUtil.getUserId();
		BankImportResultDto result = new BankImportResultDto();
		// Lines read before are found in two queries for the whole import, and an account found by its digits is looked up once per import.
		List<String> refs = lines.stream().map(BankLineDto::getRef).filter(ref -> !blank(ref)).toList();
		Set<String> seen = new HashSet<>(transactionDao.findReferences(userId, refs));
		seen.addAll(workflowDao.findReferences(userId, refs));
		Map<String, String> placed = new HashMap<>();
		List<String> storedIds = new ArrayList<>();
		for (BankLineDto line : lines) {
			check(line);
			String digits = line.getAccountDigits() == null ? "" : line.getAccountDigits().trim();
			String key = blank(line.getAccountId()) && !digits.isEmpty() ? digits + "|" + line.getBank() : null;
			if (key != null && !placed.containsKey(key)) {
				placed.put(key, accountOf(userId, line, digits));
			}
			String accountId = key == null ? accountOf(userId, line, digits) : placed.get(key);
			if (seen.contains(line.getRef())) {
				// A row imported before times were kept takes the exact time when its source is read again.
				Timestamp exact = timeOf(line.getOccurredAt());
				if (exact != null && transactionDao.setTimeIfMissing(userId, line.getRef(), exact)) {
					result.setFilled(result.getFilled() + 1);
				}
				if (accountId != null && transactionDao.assignAccountIfMissing(userId, line.getRef(), accountId)) {
					result.setMapped(result.getMapped() + 1);
				}
				result.setRepeated(result.getRepeated() + 1);
				continue;
			}
			// A payee the user has categorised before keeps that category (payee memory); an import default is replaced, a category the source chose is kept.
			if ((blank(line.getCategory()) || WealthServiceConstants.IMPORT_CATEGORIES.contains(line.getCategory())) && !blank(line.getDescription())) {
				// A rule the user made for this payee comes first, then the category of an earlier transaction with the same description.
				String ruled = transactionDao.findRuleCategory(userId, line.getDescription().trim(), blank(line.getKind()) ? kindOf(line.isDebit() ? WealthServiceConstants.DIRECTION_DEBIT
						: WealthServiceConstants.DIRECTION_CREDIT) : line.getKind().trim());
				String learned = blank(ruled) ? transactionDao.findLearnedCategory(userId, line.getDescription().trim()) : ruled;
				if (!blank(learned)) {
					line.setCategory(learned);
				}
			}
			String direction = line.isDebit() ? WealthServiceConstants.DIRECTION_DEBIT : WealthServiceConstants.DIRECTION_CREDIT;
			BigDecimal amount = line.getAmount().setScale(2, RoundingMode.HALF_UP);
			Timestamp at = timeOf(line.getOccurredAt());
			// The same amount on the same account in the same second is one transaction, whatever the text says: it is not stored again, and it gives the stored one what it lacks.
			if (at != null) {
				List<WealthTransactionEntity> sameSecond = transactionDao.findSameSecond(userId, accountId, amount, direction, at);
				if (!sameSecond.isEmpty()) {
					result.setSame(result.getSame() + 1);
					fill(result, userId, sameSecond.get(0), accountId, at, line);
					recordBalance(userId, accountId, line);
					continue;
				}
			}
			List<WealthTransactionEntity> matches = transactionDao.findStatementMatches(userId, accountId, amount, direction, line.getDay());
			String reason = !line.isSure() ? WealthServiceConstants.WORKFLOW_PARSE_UNSURE : line.isSuspicious() ? WealthServiceConstants.WORKFLOW_SUSPICIOUS : null;
			if (reason == null && !matches.isEmpty()) {
				if (matches.size() == 1 && similar(matches.get(0).getDescription(), line.getDescription())) {
					result.setSame(result.getSame() + 1);
					fill(result, userId, matches.get(0), accountId, at, line);
					recordBalance(userId, accountId, line);
					continue;
				}
				reason = WealthServiceConstants.WORKFLOW_POSSIBLE_DUPLICATE;
			}
			if (reason == null) {
				WealthTransactionEntity stored = transactionDao.insert(entityOf(userId, line, accountId, direction));
				if (stored == null) {
					result.setRepeated(result.getRepeated() + 1);
				} else {
					result.setStored(result.getStored() + 1);
					recordBalance(userId, accountId, line);
					if (stored.getId() != null) {
						storedIds.add(stored.getId());
					}
				}
			} else if (workflowDao.insert(doubtOf(userId, source, line, accountId, digits, direction, reason, matches))) {
				result.setReview(result.getReview() + 1);
			} else {
				result.setRepeated(result.getRepeated() + 1);
			}
		}
		boolean paired = (result.getStored() > 0 || result.getMapped() > 0 || result.getFilled() > 0) && transactionDao.markSelfTransfers(userId, WealthServiceConstants.SELF_TRANSFER_WINDOW_MINUTES) > 0;
		// Last, so the balance, the offers and the own-transfer pairing saw the payment as it came: a payment in one of the user's Investments categories is an investment.
		if (!storedIds.isEmpty()) {
			transactionDao.groupByCategory(userId, storedIds);
		}
		if (result.getStored() > 0 || result.getMapped() > 0 || paired) {
			nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | stored=" + result.getStored() + " same=" + result.getSame() + " review=" + result.getReview() + " repeated=" + result.getRepeated());
		return result;
	}

	// The exact time of a line (an ISO instant), cut to the second; null when the source had none or it is not a time.
	private static Timestamp timeOf(String text) {
		if (blank(text)) {
			return null;
		}
		try {
			return Timestamp.from(Instant.parse(text.trim()).truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
		} catch (RuntimeException e) {
			return null;
		}
	}

	// A line that is the same payment as a stored transaction gives it the details it lacks (account, exact time, description), never replacing one that is there. The line is counted once.
	private void fill(BankImportResultDto result, String userId, WealthTransactionEntity stored, String accountId, Timestamp at, BankLineDto line) {
		if (transactionDao.fillMissing(userId, stored, accountId, at, cut(line.getDescription(), WealthServiceConstants.TRANSACTION_DESCRIPTION_MAX_LENGTH)) > 0) {
			result.setFilled(result.getFilled() + 1);
		}
	}

	// The account the user chose (it must be theirs), else the one account of that bank whose last digits match; none when there is no single match.
	// The balance a bank SMS states after a transaction that is now counted becomes the account's reported balance, dated now so the transaction is inside it. Only a recent SMS (rules: a day) is
	// taken, so a catch-up of old messages never sets an old balance; the same figure already there is not written again. A failure here never loses the transaction.
	private void recordBalance(String userId, String accountId, BankLineDto line) {
		Timestamp at = timeOf(line.getOccurredAt());
		if (balanceDao == null || accountId == null || line.getBalance() == null || at == null
				|| at.toInstant().isBefore(Instant.now().minusSeconds(WealthServiceConstants.SMS_BALANCE_MAX_AGE_HOURS * 3600))) {
			return;
		}
		try {
			PaginationDto lookup = new PaginationDto();
			lookup.setUserId(userId);
			BigDecimal stated = line.getBalance().setScale(2, RoundingMode.HALF_UP);
			checkGap(userId, accountId, stated, lookup);
			if (balanceDao.findLatestByUser(lookup).stream().anyMatch(b -> accountId.equals(b.getAccountId()) && b.getBalance() != null && b.getBalance().compareTo(stated) == 0)) {
				return;
			}
			WealthAccountBalanceEntity entity = new WealthAccountBalanceEntity();
			entity.setActor(WealthServiceConstants.ACTOR_OWNER);
			entity.setUserId(userId);
			entity.setAccountId(accountId);
			entity.setAsOf(Timestamp.from(Instant.now()));
			entity.setBalance(stated);
			entity.setStatus(WealthServiceConstants.BALANCE_REPORTED);
			entity.setNote(WealthServiceConstants.SMS_BALANCE_NOTE);
			entity.setEnteredBy(WealthServiceConstants.SMS_BALANCE_ENTERED_BY);
			balanceDao.insert(entity);
		} catch (RuntimeException e) {
			LOGGER.warn("The balance from the SMS was not saved (" + e.getClass().getSimpleName() + ")");
		}
	}

	// Wealth's own figure for the account (its newest balance plus the transactions not yet in it) against the balance the bank stated. A gap of a rupee or more is one open Data quality line per
	// account (replaced when the gap changes); accepting it records the gap as a transaction. No gap, or no balance to compare with, closes any open line.
	private void checkGap(String userId, String accountId, BigDecimal stated, PaginationDto lookup) {
		WealthAccountBalanceEntity latest = balanceDao.findLatestByUser(lookup).stream().filter(b -> accountId.equals(b.getAccountId()) && b.getBalance() != null).findFirst().orElse(null);
		List<WealthTransactionWorkflowEntity> open = workflowDao.findOpen(userId).stream()
				.filter(r -> WealthServiceConstants.WORKFLOW_SOURCE_BALANCE.equals(r.getSource()) && accountId.equals(r.getAccountId())).toList();
		BigDecimal gap = null;
		if (latest != null) {
			BigDecimal moved = balanceDao.findMovementsByUser(lookup).stream().filter(m -> accountId.equals(m.getAccountId()) && m.getBalance() != null).map(WealthAccountBalanceEntity::getBalance).findFirst()
					.orElse(BigDecimal.ZERO);
			gap = stated.subtract(latest.getBalance().add(moved)).setScale(2, RoundingMode.HALF_UP);
		}
		final BigDecimal size = gap == null ? null : gap.abs();
		if (gap == null || gap.abs().compareTo(WealthServiceConstants.BALANCE_GAP_MIN) < 0) {
			open.forEach(r -> workflowDao.decide(userId, r.getId(), WealthServiceConstants.WORKFLOW_DISMISSED));
			return;
		}
		String direction = gap.signum() < 0 ? WealthServiceConstants.DIRECTION_DEBIT : WealthServiceConstants.DIRECTION_CREDIT;
		if (open.stream().anyMatch(r -> r.getAmount() != null && r.getAmount().compareTo(size) == 0 && direction.equals(r.getDirection()))) {
			return;
		}
		open.forEach(r -> workflowDao.decide(userId, r.getId(), WealthServiceConstants.WORKFLOW_DISMISSED));
		BigDecimal expected = stated.subtract(gap);
		WealthTransactionWorkflowEntity entity = new WealthTransactionWorkflowEntity();
		entity.setUserId(userId);
		entity.setSourceRef(WealthServiceConstants.BALANCE_GAP_REF_PREFIX + accountId + ":" + Instant.now().toEpochMilli());
		entity.setOccurredOn(LocalDate.now().toString());
		entity.setDescription(cut("Bank balance " + stated.toPlainString() + " is " + gap.abs().toPlainString() + (gap.signum() < 0 ? " lower" : " higher") + " than Wealth's figure "
				+ expected.toPlainString(), WealthServiceConstants.STATEMENT_DESCRIPTION_MAX_LENGTH));
		entity.setAmount(gap.abs());
		entity.setDirection(direction);
		entity.setAccountId(accountId);
		entity.setReason(WealthServiceConstants.WORKFLOW_BALANCE_GAP);
		entity.setCandidateIds("");
		entity.setSource(WealthServiceConstants.WORKFLOW_SOURCE_BALANCE);
		workflowDao.insert(entity);
	}

	private String accountOf(String userId, BankLineDto line, String digits) {
		if (!blank(line.getAccountId())) {
			if (!transactionDao.accountBelongsTo(userId, line.getAccountId())) {
				throw new KarthiException(BaseError.TRANSACTION_INVALID);
			}
			return line.getAccountId();
		}
		List<String> accounts = digits.isEmpty() ? List.of()
				: blank(line.getBank()) ? transactionDao.findAccountIdsByDigits(userId, digits) : transactionDao.findAccountIdsByLastDigits(userId, digits, line.getBank());
		return accounts.size() == 1 ? accounts.get(0) : null;
	}

	private static void check(BankLineDto line) {
		if (line == null || blank(line.getRef()) || line.getRef().length() > WealthServiceConstants.STATEMENT_REF_MAX_LENGTH || line.getDay() == null || !DAY.matcher(line.getDay()).matches()
				|| line.getAmount() == null || line.getAmount().signum() <= 0 || !validDay(line.getDay())) {
			throw new KarthiException(BaseError.TRANSACTION_INVALID);
		}
	}

	private static boolean validDay(String day) {
		try {
			return LocalDate.parse(day).toString().equals(day);
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static boolean blank(String text) {
		return text == null || text.isBlank();
	}

	// Two descriptions are alike when they share enough words of three letters or more (Jaccard). With no words on either side there is nothing to compare, so they count as alike.
	static boolean similar(String first, String second) {
		Set<String> a = words(first);
		Set<String> b = words(second);
		if (a.isEmpty() || b.isEmpty()) {
			return true;
		}
		Set<String> both = new HashSet<>(a);
		both.retainAll(b);
		Set<String> either = new HashSet<>(a);
		either.addAll(b);
		return (double) both.size() / either.size() >= WealthServiceConstants.STATEMENT_SIMILARITY_MIN;
	}

	private static Set<String> words(String text) {
		Set<String> words = new HashSet<>();
		if (text != null) {
			for (String word : text.toUpperCase().split("[^A-Z0-9]+")) {
				if (word.length() >= WealthServiceConstants.STATEMENT_TOKEN_MIN_LENGTH) {
					words.add(word);
				}
			}
		}
		return words;
	}

	private static String cut(String text, int max) {
		String value = text == null ? "" : text.trim();
		return value.length() > max ? value.substring(0, max) : value;
	}

	private static WealthTransactionEntity entityOf(String userId, BankLineDto line, String accountId, String direction) {
		WealthTransactionEntity entity = new WealthTransactionEntity();
		entity.setUserId(userId);
		entity.setKind(blank(line.getKind()) ? kindOf(direction) : line.getKind().trim());
		entity.setCategory(blank(line.getCategory()) ? WealthServiceConstants.STATEMENT_CATEGORY : cut(line.getCategory(), WealthServiceConstants.TRANSACTION_CATEGORY_MAX_LENGTH));
		entity.setDescription(cut(line.getDescription(), WealthServiceConstants.TRANSACTION_DESCRIPTION_MAX_LENGTH));
		entity.setAmount(line.getAmount().setScale(2, RoundingMode.HALF_UP));
		entity.setAccountId(accountId);
		entity.setOccurredOn(line.getDay());
		entity.setOccurredAt(timeOf(line.getOccurredAt()));
		entity.setExternalRef(line.getRef());
		entity.setReviewStatus(WealthServiceConstants.REVIEW_ACCEPTED);
		return entity;
	}

	private static String kindOf(String direction) {
		return WealthServiceConstants.DIRECTION_CREDIT.equals(direction) ? WealthServiceConstants.STATEMENT_KIND_INCOME : WealthServiceConstants.STATEMENT_KIND_DEBIT;
	}

	private static WealthTransactionWorkflowEntity doubtOf(String userId, String source, BankLineDto line, String accountId, String digits, String direction, String reason,
			List<WealthTransactionEntity> matches) {
		WealthTransactionWorkflowEntity entity = new WealthTransactionWorkflowEntity();
		entity.setUserId(userId);
		entity.setSourceRef(line.getRef());
		entity.setOccurredOn(line.getDay());
		entity.setDescription(cut(line.getDescription(), WealthServiceConstants.STATEMENT_DESCRIPTION_MAX_LENGTH));
		entity.setAmount(line.getAmount().setScale(2, RoundingMode.HALF_UP));
		entity.setDirection(direction);
		entity.setAccountId(accountId);
		entity.setAccountHint(digits.isEmpty() ? null : cut(digits, WealthServiceConstants.STATEMENT_DIGITS_MAX_LENGTH));
		entity.setReason(reason);
		entity.setCandidateIds(String.join(",", matches.stream().map(WealthTransactionEntity::getId).toList()));
		entity.setSource(source);
		return entity;
	}

	// ---- the Data quality screen ----

	@Override
	public List<WorkflowItemDto> list() {
		String userId = RequestHeaderUtil.getUserId();
		List<WorkflowItemDto> items = new ArrayList<>();
		for (WealthTransactionWorkflowEntity row : workflowDao.findOpen(userId)) {
			WorkflowItemDto item = new WorkflowItemDto();
			item.setId(row.getId());
			item.setSource(row.getSource());
			item.setReason(row.getReason());
			item.setOccurredOn(row.getOccurredOn());
			item.setDescription(row.getDescription());
			item.setAmount(row.getAmount());
			item.setDirection(row.getDirection());
			item.setAccountId(row.getAccountId());
			item.setAccount(accountLabel(userId, row.getAccountId()));
			item.setAccountHint(row.getAccountId() == null ? row.getAccountHint() : null);
			for (WealthTransactionEntity candidate : transactionDao.findByIds(userId, ids(row.getCandidateIds()))) {
				TransactionDto dto = new TransactionDto();
				dto.setId(candidate.getId());
				dto.setKind(candidate.getKind());
				dto.setCategory(candidate.getCategory());
				dto.setDescription(candidate.getDescription());
				dto.setAmount(candidate.getAmount());
				dto.setAccountId(candidate.getAccountId());
				dto.setAccount(candidate.getAccount());
				dto.setOccurredOn(candidate.getOccurredOn());
				item.getCandidates().add(dto);
			}
			items.add(item);
		}
		return items;
	}

	private String accountLabel(String userId, String accountId) {
		if (accountId == null) {
			return WealthServiceConstants.TRANSACTION_UNASSIGNED;
		}
		PaginationDto lookup = new PaginationDto();
		lookup.setUserId(userId);
		lookup.setId(accountId);
		WealthAccountEntity account = accountDao.findById(lookup);
		return account == null ? WealthServiceConstants.TRANSACTION_UNASSIGNED : (account.getAccountName() + (account.getMaskedIdentifier() == null ? "" : " " + account.getMaskedIdentifier())).trim();
	}

	private static List<String> ids(String csv) {
		return blank(csv) ? List.of() : List.of(csv.split(","));
	}

	@Override
	public Boolean decide(WorkflowDecisionRequestDto request) {
		String methodName = "decide";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String decision = request.getDecision() == null ? "" : request.getDecision().trim();
		if (WealthServiceConstants.DECISION_RESTORE.equals(decision)) {
			// Undo of Ignore: no transaction or balance row was written by a dismissal, so only the line's state returns.
			// One open balance-gap line per account: an older one cannot come back beside a newer open one.
			WealthTransactionWorkflowEntity dismissed = workflowDao.find(userId, request.getId());
			if (dismissed != null && WealthServiceConstants.WORKFLOW_SOURCE_BALANCE.equals(dismissed.getSource()) && dismissed.getAccountId() != null
					&& workflowDao.findOpen(userId).stream().anyMatch(r -> WealthServiceConstants.WORKFLOW_SOURCE_BALANCE.equals(r.getSource()) && dismissed.getAccountId().equals(r.getAccountId()))) {
				throw new KarthiException(BaseError.WORKFLOW_DECISION_INVALID);
			}
			if (!workflowDao.restore(userId, request.getId())) {
				throw new KarthiException(BaseError.WORKFLOW_NOT_FOUND);
			}
			nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
			return true;
		}
		WealthTransactionWorkflowEntity row = workflowDao.find(userId, request.getId());
		if (row == null || !WealthServiceConstants.WORKFLOW_OPEN.equals(row.getStatus())) {
			throw new KarthiException(BaseError.WORKFLOW_NOT_FOUND);
		}
		String status;
		switch (decision) {
		case WealthServiceConstants.DECISION_MERGE -> {
			if (ids(row.getCandidateIds()).isEmpty()) {
				throw new KarthiException(BaseError.WORKFLOW_DECISION_INVALID);
			}
			status = WealthServiceConstants.WORKFLOW_MERGED;
		}
		case WealthServiceConstants.DECISION_ACCEPT -> {
			// The account the user chose on the screen (for a line the reader could not place) must be theirs; without one the line keeps what the reader found.
			String chosen = request.getAccountId() == null ? "" : request.getAccountId().trim();
			if (!chosen.isEmpty() && (!ID_SHAPE.matcher(chosen).matches() || !transactionDao.accountBelongsTo(userId, chosen))) {
				throw new KarthiException(BaseError.TRANSACTION_INVALID);
			}
			WealthTransactionEntity entity = new WealthTransactionEntity();
			entity.setUserId(userId);
			entity.setKind(kindOf(row.getDirection()));
			String accepted = transactionDao.findRuleCategory(userId, row.getDescription(), entity.getKind());
			entity.setCategory(!blank(accepted) ? accepted : WealthServiceConstants.WORKFLOW_SOURCE_ALERT.equals(row.getSource()) ? WealthServiceConstants.GMAIL_CATEGORY
					: WealthServiceConstants.WORKFLOW_SOURCE_BALANCE.equals(row.getSource()) ? WealthServiceConstants.SMS_CATEGORY : WealthServiceConstants.STATEMENT_CATEGORY);
			entity.setDescription(cut(row.getDescription(), WealthServiceConstants.TRANSACTION_DESCRIPTION_MAX_LENGTH));
			entity.setAmount(row.getAmount());
			entity.setAccountId(chosen.isEmpty() ? row.getAccountId() : chosen);
			entity.setOccurredOn(row.getOccurredOn());
			entity.setExternalRef(row.getSourceRef());
			entity.setReviewStatus(WealthServiceConstants.REVIEW_ACCEPTED);
			WealthTransactionEntity stored = transactionDao.insert(entity);
			if (stored != null && stored.getId() != null) {
				transactionDao.groupByCategory(userId, List.of(stored.getId()));
			}
			status = WealthServiceConstants.WORKFLOW_ACCEPTED;
		}
		case WealthServiceConstants.DECISION_DISMISS -> status = WealthServiceConstants.WORKFLOW_DISMISSED;
		default -> throw new KarthiException(BaseError.WORKFLOW_DECISION_INVALID);
		}
		if (!workflowDao.decide(userId, row.getId(), status)) {
			throw new KarthiException(BaseError.WORKFLOW_NOT_FOUND);
		}
		if (WealthServiceConstants.WORKFLOW_ACCEPTED.equals(status)) {
			nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | " + status);
		return true;
	}
}

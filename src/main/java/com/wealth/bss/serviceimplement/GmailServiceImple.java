package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthCommonConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.dao.IfWealthStatementFigureDao;
import com.wealth.bss.common.model.dao.IfWealthTransactionDao;
import com.wealth.bss.common.model.dao.IfWealthUserConnectionDao;
import com.wealth.bss.common.model.entity.WealthCommonConnectionEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.common.model.entity.WealthStatementFigureEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.serviceinterface.IfBankImportService;
import com.wealth.common.model.dto.transaction.BankImportResultDto;
import com.wealth.common.model.dto.transaction.BankLineDto;
import com.wealth.bss.common.model.entity.WealthUserConnectionEntity;
import com.wealth.bss.config.BankAlertParser;
import com.wealth.bss.config.AiAgentClient;
import com.wealth.bss.config.GeminiClient;
import com.wealth.bss.config.GmailClient;
import com.wealth.bss.config.GmailJobSettings;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.config.StatementReader;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfGmailService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.GmailAppSaveRequestDto;
import com.wealth.common.model.dto.admin.GmailAutoSaveRequestDto;
import com.wealth.common.model.dto.admin.GmailConnectRequestDto;
import com.wealth.common.model.dto.admin.GmailConnectUrlDto;
import com.wealth.common.model.dto.admin.GmailFetchResultDto;
import com.wealth.common.model.dto.admin.GmailFinishRequestDto;
import com.wealth.common.model.dto.admin.GmailMailboxDto;
import com.wealth.common.model.dto.admin.GmailMailboxRequestDto;
import com.wealth.common.model.dto.admin.GmailPendingItemDto;
import com.wealth.common.model.dto.admin.GmailReviewRequestDto;
import com.wealth.common.model.dto.admin.GmailStatementResultDto;
import com.wealth.common.model.dto.admin.GmailStatementRowDto;
import com.wealth.common.model.dto.admin.GmailStatementSettingsRequestDto;
import com.wealth.common.model.dto.admin.GmailStatusDto;
import com.wealth.common.model.dto.admin.StatementAcceptRequestDto;
import com.wealth.common.model.dto.admin.StatementHistoryDto;
import com.wealth.common.model.dto.admin.StatementDownloadRequestDto;
import com.wealth.common.model.dto.admin.StatementFileDto;
import com.wealth.common.model.dto.admin.StatementRetryRequestDto;
import com.wealth.common.model.dto.admin.StatementUploadRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class GmailServiceImple implements IfGmailService {

	private static final KarthiLogger LOGGER = new KarthiLogger(GmailServiceImple.class);
	private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}\\s]");
	private static final Pattern PAN_SHAPE = Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
	private static final Pattern DOB_SHAPE = Pattern.compile("^[0-9]{8}$");
	private static final String KEY_PAN = "pan";
	private static final String KEY_DOB = "dob";
	private static final String KEY_NAME = "name4";
	// Extra statement passwords the user added, kept in the same encrypted block as cred:<label>.
	private static final String KEY_CRED = "cred:";
	private static final Pattern CRED_LABEL = Pattern.compile("^[A-Za-z0-9 _-]{1,30}$");
	private static final int CRED_MAX = 10;
	// passwords the user typed and chose to keep, one per line
	private static final String KEY_EXTRA = "extraPasswords";
	private static final int EXTRA_PASSWORDS_MAX = 5;
	private static final int UPLOAD_MAX_BYTES = 5_000_000;
	private static final byte[] PDF_MAGIC = { '%', 'P', 'D', 'F' };
	private static final int STATEMENT_SOURCE_MAX = 120;
	private static final Pattern NAME_SHAPE = Pattern.compile("^[A-Z]{4}$");
	// what the last read found, kept in the same encrypted block: lines joined by a line break, and the time in milliseconds
	private static final String KEY_UNREAD = "lastUnread";
	private static final String KEY_BALANCES = "lastBalances";
	private static final String KEY_BALANCES_AT = "lastBalancesAt";
	private static final String KEY_FIGURES = "lastFigures";
	private static final String KEY_FIGURES_AT = "lastFiguresAt";
	private static final String KEY_OPENED = "lastOpened";
	private static final String KEY_LOCKED = "lastLocked";
	private static final int KEPT_LINES_MAX = 40;
	private static final int KEPT_LINE_LENGTH = 200;
	// The name a credit card gives a payment received from a bank account, so the card's own statement finds the same row.
	private static final String CARD_REPAYMENT = "Repayment";
	private static final String OTHER_BANKS = String.join(" OR ", BankAlertParser.BANK_DOMAINS.keySet()) + " OR bank.in";
	private static final Pattern ID_SHAPE =Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
	private static final String OK = "ok";
	private static final String FAILED = "failed";
	private static final String GMAIL_LABEL = "Gmail (bank alerts)";
	private static final String GMAIL_ADDRESS = "https://gmail.googleapis.com";
	private static final String STATE_SEPARATOR = "|";
	private static final String KEY_STATEMENT_DAYS = "statementDays";
	private static final String KEY_STATEMENT_MAX = "statementMax";
	private static final String KEY_ALERT_DAYS = "alertDays";
	// the user's timed read: the switch ("true") and the interval in minutes, in the same encrypted block
	private static final String KEY_AUTO = "autoFetch";
	private static final String KEY_INTERVAL = "intervalMinutes";
	private static final String KEY_STATEMENT_INTERVAL = "statementIntervalMinutes";
	private static final int HELP_TEXT_REPAIR_MAX = 40;
	private static final ObjectMapper MAPPER = new ObjectMapper();

	// The Google client as saved: both values, the API address from the main row, and how far back and how many mails a read looks at.
	private record App(String clientId, String clientSecret, String baseUrl, int statementDays, int statementMax, int alertDays) {
	}

	private final IfRequestContextService requestContextService;
	private final IfWealthConnectionDao connectionDao;
	private final IfWealthCommonConnectionDao commonDao;
	private final IfWealthUserConnectionDao userDao;
	// Set by Spring after construction; without it an uploaded fund statement is read like any other.
	private com.wealth.bss.serviceinterface.IfMutualFundService mutualFunds;

	@org.springframework.beans.factory.annotation.Autowired(required = false)
	public void setMutualFunds(com.wealth.bss.serviceinterface.IfMutualFundService mutualFunds) {
		this.mutualFunds = mutualFunds;
	}
	private final IfWealthTransactionDao transactionDao;
	private final IfNexusReadService nexusReadService;
	private final SettingsCipher cipher;
	private final GmailClient client;
	private final IfBankImportService importService;
	private final IfWealthStatementFigureDao statementDao;
	private final GeminiClient gemini;
	private final AiAgentClient agent;
	private final GmailJobSettings jobs;

	public GmailServiceImple(IfRequestContextService requestContextService, IfWealthConnectionDao connectionDao, IfWealthCommonConnectionDao commonDao,
			IfWealthUserConnectionDao userDao, IfWealthTransactionDao transactionDao, IfNexusReadService nexusReadService, SettingsCipher cipher, GmailClient client, IfBankImportService importService,
			IfWealthStatementFigureDao statementDao, GeminiClient gemini, AiAgentClient agent, GmailJobSettings jobs) {
		this.jobs = jobs;
		this.statementDao = statementDao;
		this.gemini = gemini;
		this.agent = agent;
		this.importService = importService;
		this.requestContextService = requestContextService;
		this.connectionDao = connectionDao;
		this.commonDao = commonDao;
		this.userDao = userDao;
		this.transactionDao = transactionDao;
		this.nexusReadService = nexusReadService;
		this.cipher = cipher;
		this.client = client;
	}

	@Override
	public GmailStatusDto statementSave(GmailStatementSettingsRequestDto request) {
		String methodName = "statementSave";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		String pan = request == null || request.getPan() == null ? "" : request.getPan().trim().toUpperCase(Locale.ROOT);
		String dob = request == null || request.getDob() == null ? "" : request.getDob().trim();
		String name = request == null || request.getName4() == null ? "" : request.getName4().trim().toUpperCase(Locale.ROOT);
		if ((!pan.isEmpty() && !PAN_SHAPE.matcher(pan).matches()) || (!dob.isEmpty() && !validBirthDate(dob)) || (!name.isEmpty() && !NAME_SHAPE.matcher(name).matches())) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		Map<String, String> values = unpack(row.getCredentialEnc());
		if (!name.isEmpty()) {
			values.put(KEY_NAME, name);
		}
		if (!pan.isEmpty()) {
			values.put(KEY_PAN, pan);
		}
		if (!dob.isEmpty()) {
			values.put(KEY_DOB, dob);
		}
		String removeLabel = request == null || request.getRemoveExtra() == null ? "" : request.getRemoveExtra().trim();
		String extraLabel = request == null || request.getExtraLabel() == null ? "" : request.getExtraLabel().trim();
		String extraValue = request == null || request.getExtraValue() == null ? "" : request.getExtraValue().trim();
		if (!extraLabel.isEmpty() || !extraValue.isEmpty()) {
			boolean isNew = !values.containsKey(KEY_CRED + extraLabel);
			if (!CRED_LABEL.matcher(extraLabel).matches() || extraValue.isEmpty() || extraValue.length() > WealthServiceConstants.STATEMENT_PASSWORD_MAX || extraValue.chars().anyMatch(c -> c < ' ' || c == 127)
					|| (isNew && values.keySet().stream().filter(k -> k.startsWith(KEY_CRED)).count() >= CRED_MAX)) {
				throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
			}
			values.put(KEY_CRED + extraLabel, extraValue);
		}
		if (!removeLabel.isEmpty()) {
			values.remove(KEY_CRED + removeLabel);
		}
		boolean anyExtra = values.keySet().stream().anyMatch(k -> k.startsWith(KEY_CRED));
		if (removeLabel.isEmpty() && blank(values.get(KEY_PAN)) && blank(values.get(KEY_DOB)) && !anyExtra) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		userDao.saveCredential(userId, WealthServiceConstants.GMAIL_USER, cipher.encrypt(pack(values)));
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return statusOf(userId);
	}

	@Override
	public GmailStatusDto autoSave(GmailAutoSaveRequestDto request) {
		String methodName = "autoSave";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		Integer minutes = request == null ? null : request.getIntervalMinutes();
		Integer statementMinutes = request == null ? null : request.getStatementIntervalMinutes();
		if (request == null || (request.getAutoFetch() == null && minutes == null && statementMinutes == null) || (minutes != null && !jobs.allowed(minutes))
				|| (statementMinutes != null && !jobs.allowedForStatements(statementMinutes))) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		Map<String, String> values = unpack(row.getCredentialEnc());
		if (request.getAutoFetch() != null) {
			values.put(KEY_AUTO, String.valueOf(request.getAutoFetch()));
		}
		if (minutes != null) {
			values.put(KEY_INTERVAL, String.valueOf(minutes));
		}
		if (statementMinutes != null) {
			values.put(KEY_STATEMENT_INTERVAL, String.valueOf(statementMinutes));
		}
		userDao.saveCredential(userId, WealthServiceConstants.GMAIL_USER, cipher.encrypt(pack(values)));
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return statusOf(userId);
	}

	// Every connected user with the timed read on and the interval that applies to them (their own while an admin still allows it, else the default). Nobody while the Google client is not set up.
	@Override
	public List<AutoFetch> autoFetchUsers() {
		List<AutoFetch> users = new ArrayList<>();
		if (app() == null) {
			return users;
		}
		for (WealthUserConnectionEntity row : userDao.findByProvider(WealthServiceConstants.GMAIL_USER)) {
			Map<String, String> values = unpack(row.getCredentialEnc());
			if ("true".equals(values.get(KEY_AUTO)) && !mailboxes(row.getUserId()).isEmpty()) {
				users.add(new AutoFetch(row.getUserId(), intervalOf(values), statementIntervalOf(values)));
			}
		}
		return users;
	}

	private int intervalOf(Map<String, String> values) {
		try {
			return jobs.intervalOr(Integer.parseInt(values.getOrDefault(KEY_INTERVAL, "")));
		} catch (NumberFormatException e) {
			return jobs.current().defaultMinutes();
		}
	}

	// The user's own statements interval; until they pick one it follows their alerts interval (as the single interval did before).
	private int statementIntervalOf(Map<String, String> values) {
		try {
			return jobs.statementIntervalOr(Integer.parseInt(values.getOrDefault(KEY_STATEMENT_INTERVAL, "")));
		} catch (NumberFormatException e) {
			return jobs.statementIntervalOr(intervalOf(values));
		}
	}

	@Override
	public GmailStatementSettingsRequestDto statementReveal() {
		WealthUserConnectionEntity row = userDao.find(currentUser(), WealthServiceConstants.GMAIL_USER);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		Map<String, String> values = unpack(row.getCredentialEnc());
		GmailStatementSettingsRequestDto shown = new GmailStatementSettingsRequestDto();
		shown.setPan(values.getOrDefault(KEY_PAN, ""));
		shown.setDob(values.getOrDefault(KEY_DOB, ""));
		shown.setName4(values.getOrDefault(KEY_NAME, ""));
		Map<String, String> extras = new LinkedHashMap<>();
		values.forEach((key, value) -> {
			if (key.startsWith(KEY_CRED)) {
				extras.put(key.substring(KEY_CRED.length()), value);
			}
		});
		shown.setExtras(extras);
		return shown;
	}

	@Override
	public GmailStatusDto statementClear() {
		String userId = currentUser();
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		Map<String, String> values = unpack(row.getCredentialEnc());
		credentialKeys(values).forEach(values::remove);
		userDao.saveCredential(userId, WealthServiceConstants.GMAIL_USER, cipher.encrypt(pack(values)));
		return statusOf(userId);
	}

	@Override
	public GmailStatementResultDto statements() {
		String methodName = "statements";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		App app = requireApp();
		Map<String, String> values = unpack(row.getCredentialEnc());
		List<String> passwords = passwordsFor(values);
		List<Mailbox> boxes = mailboxes(userId);
		if (passwords.isEmpty() || boxes.isEmpty()) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		GmailStatementResultDto result = new GmailStatementResultDto();
		List<String> figures = new ArrayList<>();
		AiBudget ai = new AiBudget(values.get(KEY_NAME));
		int failedBoxes = 0;
		// Every connected mailbox is read in turn; one that cannot be read is counted and the others go on. The same password list opens the statements of all of them.
		for (Mailbox box : boxes) {
			try {
				String access = client.accessToken(app.clientId(), app.clientSecret(), box.values().get("refreshToken"));
				for (String id : client.messageIds(app.baseUrl(), access, WealthServiceConstants.GMAIL_STATEMENT_QUERY.replace(WealthServiceConstants.GMAIL_DAYS_TOKEN, String.valueOf(app.statementDays())), app.statementMax())) {
					result.setRead(result.getRead() + 1);
					// One mail Gmail will not give is skipped and counted; it does not stop the others.
					try {
						for (GmailClient.Attachment pdf : client.pdfAttachments(app.baseUrl(), access, id)) {
							openStatement(userId, refOf(box.slot(), id), pdf.name(), WealthServiceConstants.STATEMENT_ORIGIN_GMAIL, client.attachment(app.baseUrl(), access, id, pdf.id()), passwords, result, figures, ai, stamp(pdf));
						}
					} catch (IllegalStateException e) {
						result.setFailed(result.getFailed() + 1);
						LOGGER.warn("A statement mail could not be read: " + e.getMessage());
					}
				}
			} catch (IllegalStateException e) {
				LOGGER.warn("Gmail statement read failed: " + e.getMessage());
				failedBoxes++;
			}
		}
		if (failedBoxes == boxes.size()) {
			throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
		}
		if (result.getFailed() > 0 && result.getOpened() + result.getLocked() == 0) {
			throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
		}
		result.setFigures(figures);
		Map<String, String> kept = new LinkedHashMap<>();
		kept.put(KEY_FIGURES, lines(figures));
		kept.put(KEY_FIGURES_AT, String.valueOf(System.currentTimeMillis()));
		kept.put(KEY_OPENED, String.valueOf(result.getOpened()));
		kept.put(KEY_LOCKED, String.valueOf(result.getLocked()));
		remember(userId, kept);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | opened=" + result.getOpened() + " locked=" + result.getLocked());
		return result;
	}

	// The transaction rows of an opened statement as the JSON kept on its row (date, time, description, amount, direction, sure). Nothing goes to Transactions until the user accepts the statement.
	private String rowsJson(List<StatementReader.Line> rows) {
		List<Map<String, Object>> list = new ArrayList<>();
		for (StatementReader.Line row : rows) {
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("day", row.day());
			one.put("time", row.time());
			one.put("description", row.description());
			one.put("amount", row.amount().toPlainString());
			one.put("debit", row.debit());
			one.put("sure", row.sure());
			if (row.kind() != null) {
				one.put("kind", row.kind());
			}
			if (row.pair() != null) {
				one.put("pair", row.pair());
			}
			list.add(one);
		}
		try {
			return MAPPER.writeValueAsString(list);
		} catch (IOException e) {
			throw new IllegalStateException("The statement rows could not be kept");
		}
	}

	@Override
	public BankImportResultDto statementAccept(StatementAcceptRequestDto request) {
		String methodName = "statementAccept";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthStatementFigureEntity statement = statementDao.find(userId, request.getId());
		if (statement == null || !WealthServiceConstants.STATEMENT_OPENED.equals(statement.getStatus())) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		List<Map<String, Object>> rows;
		try {
			rows = MAPPER.readValue(statement.getLines() == null ? "[]" : statement.getLines(), new TypeReference<List<Map<String, Object>>>() {
			});
		} catch (IOException e) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		String accountId = request.getAccountId() == null || request.getAccountId().isBlank() ? null : request.getAccountId().trim();
		if (accountId != null && (!ID_SHAPE.matcher(accountId).matches() || !transactionDao.accountBelongsTo(userId, accountId))) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		String cardAccountId = request.getCardAccountId() == null || request.getCardAccountId().isBlank() ? null : request.getCardAccountId().trim();
		if (cardAccountId != null && (!ID_SHAPE.matcher(cardAccountId).matches() || !transactionDao.accountBelongsTo(userId, cardAccountId))) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		// Each row is checked on its own by the import: a new one is stored as a transaction, one already there is skipped, one with a problem goes to the Data quality review as its own item.
		// Rows go in by date and time, oldest first, so the list shows them in the order they happened. The reference is made from the statement and the row, so accepting again repeats nothing.
		List<BankLineDto> lines = new ArrayList<>();
		List<String> order = new ArrayList<>();
		int index = 0;
		for (Map<String, Object> row : rows) {
			String day = String.valueOf(row.get("day"));
			String time = row.get("time") == null ? "" : String.valueOf(row.get("time"));
			String description = String.valueOf(row.get("description"));
			BigDecimal amount = new BigDecimal(String.valueOf(row.get("amount")));
			BankLineDto line = new BankLineDto();
			line.setRef(WealthServiceConstants.STATEMENT_REF_PREFIX + digest(statement.getMailRef() + "|" + statement.getSource() + "|" + index + "|" + day + "|" + time + "|" + amount.toPlainString() + "|" + description));
			line.setDay(day);
			line.setDescription(description.length() > WealthServiceConstants.STATEMENT_DESCRIPTION_MAX_LENGTH ? description.substring(0, WealthServiceConstants.STATEMENT_DESCRIPTION_MAX_LENGTH) : description);
			line.setAmount(amount);
			line.setDebit(Boolean.TRUE.equals(row.get("debit")));
			line.setSure(Boolean.TRUE.equals(row.get("sure")));
			if (row.get("kind") instanceof String kind && WealthServiceConstants.TRANSACTION_KINDS.contains(kind)) {
				line.setKind(kind);
			}
			line.setAccountId(accountId);
			line.setSuspicious(java.time.LocalDate.parse(day).isAfter(java.time.LocalDate.now().plusDays(1)));
			lines.add(line);
			order.add(day + " " + time + " " + String.format("%06d", index));
			index++;
			// A payment to the credit card also reaches the card account, as the repayment it is there; the card's own statement later finds it already saved.
			if (cardAccountId != null && "card".equals(row.get("pair"))) {
				BankLineDto repayment = new BankLineDto();
				repayment.setRef(WealthServiceConstants.STATEMENT_REF_PREFIX + digest(line.getRef() + "|card"));
				repayment.setDay(day);
				repayment.setDescription(CARD_REPAYMENT);
				repayment.setAmount(amount);
				repayment.setDebit(false);
				repayment.setSure(line.isSure());
				repayment.setKind("transfer");
				repayment.setAccountId(cardAccountId);
				repayment.setSuspicious(line.isSuspicious());
				lines.add(repayment);
				order.add(day + " " + time + " " + String.format("%06d", index));
				index++;
			}
		}
		List<Integer> sorted = new ArrayList<>();
		for (int i = 0; i < lines.size(); i++) {
			sorted.add(i);
		}
		sorted.sort((a, b) -> order.get(a).compareTo(order.get(b)));
		List<BankLineDto> inOrder = new ArrayList<>();
		sorted.forEach(i -> inOrder.add(lines.get(i)));
		BankImportResultDto imported = inOrder.isEmpty() ? new BankImportResultDto() : importService.importLines(WealthServiceConstants.WORKFLOW_SOURCE_STATEMENT, inOrder);
		statementDao.markAccepted(userId, request.getId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + inOrder.size());
		return imported;
	}

	@Override
	public List<com.wealth.common.model.dto.admin.StatementRowDto> statementRows(StatementDownloadRequestDto request) {
		String userId = currentUser();
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthStatementFigureEntity statement = statementDao.find(userId, request.getId());
		if (statement == null || !WealthServiceConstants.STATEMENT_OPENED.equals(statement.getStatus())) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		List<Map<String, Object>> rows;
		try {
			rows = MAPPER.readValue(statement.getLines() == null ? "[]" : statement.getLines(), new TypeReference<List<Map<String, Object>>>() {
			});
		} catch (IOException e) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		List<com.wealth.common.model.dto.admin.StatementRowDto> listed = new ArrayList<>();
		for (Map<String, Object> row : rows) {
			com.wealth.common.model.dto.admin.StatementRowDto dto = new com.wealth.common.model.dto.admin.StatementRowDto();
			dto.setDay(String.valueOf(row.get("day")));
			dto.setTime(row.get("time") == null ? null : String.valueOf(row.get("time")));
			dto.setDescription(String.valueOf(row.get("description")));
			dto.setAmount(new BigDecimal(String.valueOf(row.get("amount"))));
			dto.setDebit(Boolean.TRUE.equals(row.get("debit")));
			dto.setSure(Boolean.TRUE.equals(row.get("sure")));
			listed.add(dto);
		}
		// Oldest first, the order they happened (a stable sort keeps the statement's own order within a minute).
		listed.sort(java.util.Comparator.comparing((com.wealth.common.model.dto.admin.StatementRowDto row) -> row.getDay() + " " + (row.getTime() == null ? "" : row.getTime())));
		return listed;
	}

	private static String digest(String text) {
		return digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	private static String digest(byte[] bytes) {
		try {
			byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
			StringBuilder hex = new StringBuilder();
			for (int i = 0; i < 12; i++) {
				hex.append(String.format("%02x", hash[i]));
			}
			return hex.toString();
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException("No SHA-256");
		}
	}

	// A statement's figures as one JSON object (label to value), replacing what was saved for the same mail and file. A statement with no figure is not saved.
	private void saveFigures(String userId, String mailId, String source, String origin, String status, String fileName, Map<String, String> figures, String linesJson, java.sql.Timestamp receivedAt) {
		WealthStatementFigureEntity entity = new WealthStatementFigureEntity();
		entity.setUserId(userId);
		entity.setMailRef(mailId);
		entity.setSource(sourceOf(source));
		entity.setOrigin(origin);
		entity.setStatus(status);
		entity.setFileName(fileName == null || fileName.length() > WealthServiceConstants.STATEMENT_FILE_NAME_MAX ? null : fileName);
		entity.setFigures(pack(figures));
		entity.setLines(linesJson);
		entity.setReceivedAt(receivedAt);
		statementDao.upsert(entity);
	}

	private static String sourceOf(String source) {
		return source.length() > STATEMENT_SOURCE_MAX ? source.substring(0, STATEMENT_SOURCE_MAX) : source;
	}

	// The file name without .pdf and with long digit runs hidden, as shown on screen.
	private static String shownName(String fileName) {
		String name = fileName.replaceAll("(?i)\\.pdf$", "").replaceAll("\\d{6,}", "…");
		return name.isBlank() ? "statement" : name;
	}

	// Opens one PDF with the passwords. Opened: its figures are kept and its rows imported. Locked: kept as a history row with no figures. Returns whether it opened.
	// What the AI reading may use in one request: the saved first letters of the user's name (hidden before sending) and how many statements it may still read.
	private static final class AiBudget {
		private final String namePrefix;
		private int left = WealthServiceConstants.AI_STATEMENTS_PER_READ;

		private AiBudget(String namePrefix) {
			this.namePrefix = namePrefix;
		}
	}

	// What the AI read of one statement: the transaction rows and the headline figures (each already checked).
	private record AiReading(List<StatementReader.Line> rows, Map<String, String> figures) {
	}

	// A statement with no row the fixed readers know goes to the AI, with personal details hidden first: the AI agent on Vercel (Connections, provider ai-agent) when it is on, else Gemini when it is
	// on with a key. The rows come back checked and marked not sure, and wait for the user's Accept like any other. Never fails the read: no provider, no key, too long, a failed call or an answer
	// with no valid row means no rows.
	private AiReading aiRead(String text, AiBudget ai, GmailStatementResultDto result) {
		AiReading none = new AiReading(new ArrayList<>(), new LinkedHashMap<>());
		if (ai == null || ai.left <= 0 || text.length() > WealthServiceConstants.AI_TEXT_MAX) {
			return none;
		}
		WealthConnectionEntity agentRow = readyProvider(WealthServiceConstants.AI_AGENT_PROVIDER);
		WealthConnectionEntity geminiRow = agentRow == null ? readyProvider(WealthServiceConstants.GEMINI_PROVIDER) : null;
		if (agentRow == null && geminiRow == null) {
			return none;
		}
		ai.left--;
		try {
			String safe = StatementReader.redact(text, ai.namePrefix);
			String answer = agentRow != null ? agent.extractStatement(agentRow.getBaseUrl(), cipher.decrypt(agentRow.getCredentialEnc()), safe).path("answer").asText("")
					: gemini.generateJson(geminiRow.getBaseUrl(), cipher.decrypt(geminiRow.getCredentialEnc()), WealthServiceConstants.GEMINI_MODEL, StatementReader.aiPrompt(safe));
			List<StatementReader.Line> rows = StatementReader.aiLines(answer, WealthServiceConstants.AI_ROWS_MAX, WealthServiceConstants.STATEMENT_DESCRIPTION_MAX_LENGTH);
			if (!rows.isEmpty()) {
				result.setAiStatements(result.getAiStatements() + 1);
			}
			return new AiReading(rows, StatementReader.aiFigures(answer));
		} catch (RuntimeException e) {
			LOGGER.warn("The AI reading of a statement failed (" + e.getClass().getSimpleName() + ")");
			return none;
		}
	}

	// A provider row that is on, has a key and has an address; null when there is none.
	private WealthConnectionEntity readyProvider(String provider) {
		return connectionDao.findAll().stream().filter(row -> provider.equals(row.getProvider()) && row.isEnabled() && !blank(row.getCredentialEnc()) && !blank(row.getBaseUrl())).findFirst().orElse(null);
	}

	// The date Gmail gave the mail (its internal date), the file date shown on screen; null when Gmail gave none or the file was uploaded.
	private static java.sql.Timestamp stamp(GmailClient.Attachment pdf) {
		return pdf.receivedMs() > 0 ? new java.sql.Timestamp(pdf.receivedMs()) : null;
	}

	private boolean openStatement(String userId, String mailId, String fileName, String origin, byte[] pdf, List<String> passwords, GmailStatementResultDto result, List<String> figures, AiBudget ai, java.sql.Timestamp receivedAt) {
		String name = shownName(fileName);
		String text = StatementReader.text(pdf, passwords);
		if (text == null) {
			result.setLocked(result.getLocked() + 1);
			if (!result.getLockedNames().contains(name)) {
				result.getLockedNames().add(name);
			}
			saveFigures(userId, mailId, name, origin, WealthServiceConstants.STATEMENT_LOCKED, fileName, new LinkedHashMap<>(), "[]", receivedAt);
			return false;
		}
		result.setOpened(result.getOpened() + 1);
		for (String figure : StatementReader.figures(text)) {
			figures.add(name + ": " + figure);
		}
		List<StatementReader.Line> rows = StatementReader.lines(text);
		Map<String, String> figureValues = StatementReader.figureMap(text);
		if (rows.isEmpty()) {
			AiReading read = aiRead(text, ai, result);
			rows = read.rows();
			if (figureValues.isEmpty() && !read.figures().isEmpty()) {
				figureValues = read.figures();
				read.figures().forEach((label, value) -> figures.add(name + ": " + label + " " + value));
			}
		}
		saveFigures(userId, mailId, name, origin, WealthServiceConstants.STATEMENT_OPENED, fileName, figureValues, rowsJson(rows), receivedAt);
		result.setRows(result.getRows() + rows.size());
		return true;
	}

	@Override
	public List<StatementHistoryDto> statementHistory() {
		return statementDao.findHistory(currentUser()).stream().map(this::historyOf).toList();
	}

	private StatementHistoryDto historyOf(WealthStatementFigureEntity row) {
		StatementHistoryDto dto = new StatementHistoryDto();
		dto.setId(row.getId());
		dto.setName(row.getSource());
		dto.setFileName(row.getFileName());
		dto.setOrigin(row.getOrigin());
		dto.setStatus(row.getStatus());
		dto.setReceivedAt(row.getReceivedAt());
		dto.setReadAt(row.getReadAt());
		dto.setFigures(readJson(row.getFigures()));
		dto.setRowCount(row.getRowCount());
		dto.setAcceptedAt(row.getAcceptedAt());
		return dto;
	}

	@Override
	public GmailStatementResultDto statementUpload(StatementUploadRequestDto request) {
		String methodName = "statementUpload";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		String fileName = request == null || request.getFileName() == null ? "" : request.getFileName().trim();
		String typed = request == null || request.getPassword() == null ? "" : request.getPassword();
		if (fileName.isEmpty() || fileName.length() > WealthServiceConstants.STATEMENT_FILE_NAME_MAX || !fileName.toLowerCase(Locale.ROOT).endsWith(".pdf") || fileName.matches(".*\\p{Cntrl}.*")
				|| typed.length() > WealthServiceConstants.STATEMENT_PASSWORD_MAX || blank(request.getData())) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		byte[] pdf;
		try {
			pdf = java.util.Base64.getDecoder().decode(request.getData().trim());
		} catch (IllegalArgumentException e) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		if (pdf.length < PDF_MAGIC.length || pdf.length > UPLOAD_MAX_BYTES || !java.util.Arrays.equals(java.util.Arrays.copyOf(pdf, PDF_MAGIC.length), PDF_MAGIC)) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		Map<String, String> values = row == null ? new LinkedHashMap<>() : unpack(row.getCredentialEnc());
		List<String> passwords = passwordsFor(values);
		if (!typed.isEmpty()) {
			passwords.add(0, typed);
		}
		GmailStatementResultDto result = new GmailStatementResultDto();
		result.setRead(1);
		// A mutual fund statement (CAS) is not a bank statement: its funds become holdings and no bank rows are read.
		String fundText = mutualFunds == null ? null : StatementReader.text(pdf, passwords);
		if (fundText != null && mutualFunds.isStatement(fundText)) {
			List<String> saved = mutualFunds.importStatement(userId, fundText);
			result.setOpened(1);
			result.setFigures(saved.isEmpty() ? List.of("Mutual fund statement: no fund with units could be read from it.") : saved);
			if (request.isKeep() && !typed.isEmpty() && row != null) {
				keepPassword(userId, typed);
			}
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | fund statement");
			return result;
		}
		List<String> figures = new ArrayList<>();
		boolean opened = openStatement(userId, WealthServiceConstants.STATEMENT_UPLOAD_REF + digest(pdf), fileName, WealthServiceConstants.STATEMENT_ORIGIN_UPLOAD, pdf, passwords, result, figures,
				new AiBudget(values.get(KEY_NAME)), null);
		result.setFigures(figures);
		if (opened && request.isKeep() && !typed.isEmpty() && row != null) {
			keepPassword(userId, typed);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | opened=" + result.getOpened() + " locked=" + result.getLocked());
		return result;
	}

	@Override
	public GmailStatementResultDto statementRetry(StatementRetryRequestDto request) {
		String methodName = "statementRetry";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		String typed = request == null || request.getPassword() == null ? "" : request.getPassword();
		if (request == null || blank(request.getId()) || !ID_SHAPE.matcher(request.getId()).matches() || typed.isEmpty() || typed.length() > WealthServiceConstants.STATEMENT_PASSWORD_MAX) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthStatementFigureEntity statement = statementDao.find(userId, request.getId());
		if (statement == null || !WealthServiceConstants.STATEMENT_LOCKED.equals(statement.getStatus()) || !WealthServiceConstants.STATEMENT_ORIGIN_GMAIL.equals(statement.getOrigin())
				|| blank(statement.getFileName())) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		App app = requireApp();
		Map<String, String> values = unpack(row.getCredentialEnc());
		// The mail is fetched with the token of the mailbox it came from (the reference says which).
		Mailbox box = mailboxOf(userId, statement.getMailRef());
		if (box == null) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		String mailId = rawId(statement.getMailRef());
		List<String> passwords = passwordsFor(values);
		passwords.add(0, typed);
		GmailStatementResultDto result = new GmailStatementResultDto();
		result.setRead(1);
		List<String> figures = new ArrayList<>();
		try {
			String access = client.accessToken(app.clientId(), app.clientSecret(), box.values().get("refreshToken"));
			for (GmailClient.Attachment pdf : client.pdfAttachments(app.baseUrl(), access, mailId)) {
				if (pdf.name().equals(statement.getFileName())) {
					boolean opened = openStatement(userId, statement.getMailRef(), pdf.name(), WealthServiceConstants.STATEMENT_ORIGIN_GMAIL, client.attachment(app.baseUrl(), access, mailId, pdf.id()),
							passwords, result, figures, new AiBudget(values.get(KEY_NAME)), stamp(pdf));
					if (opened && request.isKeep()) {
						keepPassword(userId, typed);
					}
				}
			}
		} catch (IllegalStateException e) {
			LOGGER.warn("Gmail statement retry failed: " + e.getMessage());
			throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
		}
		result.setFigures(figures);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | opened=" + result.getOpened());
		return result;
	}

	@Override
	public GmailStatementResultDto statementAi(StatementDownloadRequestDto request) {
		String methodName = "statementAi";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		if (request == null || blank(request.getId()) || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthStatementFigureEntity statement = statementDao.find(userId, request.getId());
		if (statement == null || !WealthServiceConstants.STATEMENT_OPENED.equals(statement.getStatus()) || !WealthServiceConstants.STATEMENT_ORIGIN_GMAIL.equals(statement.getOrigin())
				|| blank(statement.getFileName()) || blank(statement.getMailRef()) || !noRows(statement.getLines())) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		App app = requireApp();
		Map<String, String> values = unpack(row.getCredentialEnc());
		Mailbox box = mailboxOf(userId, statement.getMailRef());
		if (box == null) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		String mailId = rawId(statement.getMailRef());
		GmailStatementResultDto result = new GmailStatementResultDto();
		result.setRead(1);
		List<String> figures = new ArrayList<>();
		try {
			String access = client.accessToken(app.clientId(), app.clientSecret(), box.values().get("refreshToken"));
			for (GmailClient.Attachment pdf : client.pdfAttachments(app.baseUrl(), access, mailId)) {
				if (pdf.name().equals(statement.getFileName())) {
					openStatement(userId, statement.getMailRef(), pdf.name(), WealthServiceConstants.STATEMENT_ORIGIN_GMAIL, client.attachment(app.baseUrl(), access, mailId, pdf.id()),
							passwordsFor(values), result, figures, new AiBudget(values.get(KEY_NAME)), stamp(pdf));
				}
			}
		} catch (IllegalStateException e) {
			LOGGER.warn("Gmail statement AI read failed: " + e.getMessage());
			throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
		}
		result.setFigures(figures);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + result.getRows() + " ai=" + result.getAiStatements());
		return result;
	}

	private static boolean noRows(String lines) {
		return lines == null || lines.replaceAll("\\s", "").isEmpty() || "[]".equals(lines.replaceAll("\\s", ""));
	}

	@Override
	public StatementFileDto statementDownload(StatementDownloadRequestDto request) {
		String methodName = "statementDownload";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		if (request == null || blank(request.getId()) || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthStatementFigureEntity statement = statementDao.find(userId, request.getId());
		if (statement == null || !WealthServiceConstants.STATEMENT_ORIGIN_GMAIL.equals(statement.getOrigin()) || blank(statement.getFileName()) || blank(statement.getMailRef())) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		App app = requireApp();
		Mailbox box = mailboxOf(userId, statement.getMailRef());
		if (box == null) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		String mailId = rawId(statement.getMailRef());
		try {
			String access = client.accessToken(app.clientId(), app.clientSecret(), box.values().get("refreshToken"));
			for (GmailClient.Attachment pdf : client.pdfAttachments(app.baseUrl(), access, mailId)) {
				if (pdf.name().equals(statement.getFileName())) {
					byte[] bytes = client.attachment(app.baseUrl(), access, mailId, pdf.id());
					if (bytes == null || bytes.length == 0 || bytes.length > StatementReader.MAX_BYTES) {
						throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
					}
					StatementFileDto file = new StatementFileDto();
					file.setFileName(pdf.name());
					file.setData(java.util.Base64.getEncoder().encodeToString(bytes));
					LOGGER.info(WealthServiceConstants.EXITING + methodName);
					return file;
				}
			}
		} catch (IllegalStateException e) {
			LOGGER.warn("Gmail statement download failed: " + e.getMessage());
			throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
		}
		throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
	}

	// A typed password that opened a statement is added to the saved ones (the newest first, at most five), in the same encrypted block.
	private void keepPassword(String userId, String password) {
		try {
			WealthUserConnectionEntity current = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
			if (current == null) {
				return;
			}
			Map<String, String> values = unpack(current.getCredentialEnc());
			List<String> extra = new ArrayList<>(unlines(values.get(KEY_EXTRA)));
			extra.remove(password);
			extra.add(0, password);
			values.put(KEY_EXTRA, String.join("\n", extra.subList(0, Math.min(extra.size(), EXTRA_PASSWORDS_MAX))));
			userDao.saveCredential(userId, WealthServiceConstants.GMAIL_USER, cipher.encrypt(pack(values)));
		} catch (RuntimeException e) {
			LOGGER.warn("A typed password could not be kept (" + e.getClass().getSimpleName() + ")");
		}
	}

	@Override
	public List<GmailStatementRowDto> statementList() {
		return statementDao.findByUser(currentUser()).stream().filter(row -> !"{}".equals(row.getFigures())).map(row -> {
			GmailStatementRowDto dto = new GmailStatementRowDto();
			dto.setId(row.getId());
			dto.setSource(row.getSource());
			dto.setReceivedAt(row.getReceivedAt());
			dto.setReadAt(row.getReadAt());
			dto.setFigures(readJson(row.getFigures()));
			dto.setRowCount(row.getRowCount());
			dto.setAcceptedAt(row.getAcceptedAt());
			return dto;
		}).toList();
	}

	// The passwords banks lock statements with, made from what the user saved (nothing is guessed from anywhere else): the date of birth as DDMMYYYY, DDMMYY or DDMM; the PAN in capitals
	// or small letters; and the first four letters of the name (capitals or small) with the day and month of birth (HDFC, ICICI, Axis and others use this). Each is only tried to open the
	// user's own statement.
	private static List<String> passwordsFor(Map<String, String> values) {
		List<String> all = basePasswords(values);
		values.forEach((key, value) -> {
			if (key.startsWith(KEY_CRED) && !blank(value) && !all.contains(value)) {
				all.add(value);
			}
		});
		for (String extra : unlines(values.get(KEY_EXTRA))) {
			if (!extra.isBlank() && !all.contains(extra)) {
				all.add(extra);
			}
		}
		return all;
	}

	private static List<String> basePasswords(Map<String, String> values) {
		java.util.Set<String> passwords = new java.util.LinkedHashSet<>();
		String dob = values.get(KEY_DOB);
		String pan = values.get(KEY_PAN);
		String name = values.get(KEY_NAME);
		boolean dobSet = !blank(dob) && dob.length() == 8;
		if (dobSet) {
			passwords.add(dob);
			passwords.add(dob.substring(0, 4) + dob.substring(6));
			passwords.add(dob.substring(0, 4));
		}
		if (!blank(pan)) {
			passwords.add(pan);
			passwords.add(pan.toLowerCase(Locale.ROOT));
		}
		if (!blank(name) && dobSet) {
			passwords.add(name + dob.substring(0, 4));
			passwords.add(name.toLowerCase(Locale.ROOT) + dob.substring(0, 4));
		}
		return new ArrayList<>(passwords);
	}

	// DDMMYYYY that is a real date in the past.
	private static boolean validBirthDate(String dob) {
		try {
			return DOB_SHAPE.matcher(dob).matches() && java.time.LocalDate.parse(dob, java.time.format.DateTimeFormatter.ofPattern("ddMMuuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT))
					.isBefore(java.time.LocalDate.now());
		} catch (java.time.format.DateTimeParseException e) {
			return false;
		}
	}

	@Override
	public GmailFetchResultDto fetch() {
		String methodName = "fetch";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		App app = requireApp();
		GmailFetchResultDto result = new GmailFetchResultDto();
		Map<String, String> balances = new LinkedHashMap<>();
		List<BankLineDto> lines = new ArrayList<>();
		List<String> unread = new ArrayList<>();
		List<Mailbox> boxes = mailboxes(userId);
		if (boxes.isEmpty()) {
			LOGGER.warn("Gmail read failed: No saved Gmail token");
			userDao.saveCheck(userId, WealthServiceConstants.GMAIL_USER, FAILED);
			throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
		}
		int failedBoxes = 0;
		// Every connected mailbox is read in turn; the result of each is kept on its own connection, and one that cannot be read does not stop the others.
		for (Mailbox box : boxes) {
			try {
				String access = client.accessToken(app.clientId(), app.clientSecret(), box.values().get("refreshToken"));
				java.util.Set<String> searched = new java.util.HashSet<>();
				List<String> found = client.messageIds(app.baseUrl(), access, WealthServiceConstants.GMAIL_ALERT_QUERY.replace(WealthServiceConstants.GMAIL_OTHERS_TOKEN, OTHER_BANKS).replace(WealthServiceConstants.GMAIL_DAYS_TOKEN, String.valueOf(app.alertDays())), WealthServiceConstants.GMAIL_FETCH_MAX);
					java.util.Set<String> stored = new java.util.HashSet<>(transactionDao.findReferences(userId, found.stream().map(id -> WealthServiceConstants.GMAIL_REF_PREFIX + refOf(box.slot(), id)).toList()));
					for (String id : found) {
					searched.add(id);
					// A mail already stored as a transaction is not downloaded again.
					if (stored.contains(WealthServiceConstants.GMAIL_REF_PREFIX + refOf(box.slot(), id))) {
						continue;
					}
					GmailClient.Message mail = client.message(app.baseUrl(), access, id);
					result.setRead(result.getRead() + 1);
					BankAlertParser.Alert alert = BankAlertParser.parse(mail.from(), mail.text(), mail.receivedAt() > 0 ? java.time.Instant.ofEpochMilli(mail.receivedAt()).atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate().toString() : null);
					if (alert == null) {
						result.setSkipped(result.getSkipped() + 1);
						noteUnread(unread, mail.subject());
						continue;
					}
					lines.add(lineOf(refOf(box.slot(), id), alert, mail.receivedAt()));
					if (alert.balance() != null && !balances.containsKey(alert.bank() + alert.lastDigits())) {
						balances.put(alert.bank() + alert.lastDigits(), alert.bank() + " ••" + alert.lastDigits() + ": ₹" + alert.balance().toPlainString() + " on " + alert.date());
					}
				}
				// Mails from the bank senders that the search above did not take: only their subject lines are read, so a new wording shows up here instead of being lost.
				int looked = 0;
				for (String id : client.messageIds(app.baseUrl(), access, WealthServiceConstants.GMAIL_SENDER_QUERY.replace(WealthServiceConstants.GMAIL_OTHERS_TOKEN, OTHER_BANKS).replace(WealthServiceConstants.GMAIL_DAYS_TOKEN, String.valueOf(app.alertDays())), WealthServiceConstants.GMAIL_FETCH_MAX)) {
					if (searched.contains(id)) {
						continue;
					}
					if (looked++ >= WealthServiceConstants.GMAIL_UNREAD_LOOK_MAX) {
						break;
					}
					noteUnread(unread, client.subject(app.baseUrl(), access, id));
				}
				repairHelpTextNames(userId, box.slot(), app.baseUrl(), access);
				userDao.saveCheck(userId, box.provider(), OK);
			} catch (IllegalStateException e) {
				LOGGER.warn("Gmail read failed: " + e.getMessage());
				userDao.saveCheck(userId, box.provider(), FAILED);
				failedBoxes++;
			}
		}
		if (failedBoxes == boxes.size()) {
			throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
		}
		// No doubt = stored at once; a repeat = skipped; a duplicate-looking or fake-looking alert = the Data quality screen.
		BankImportResultDto imported = importService.importLines(WealthServiceConstants.WORKFLOW_SOURCE_ALERT, lines);
		result.setAdded(imported.getStored());
		result.setDuplicates(imported.getSame() + imported.getRepeated());
		result.setMapped(imported.getMapped());
		result.setReview(imported.getReview());
		result.setBalancesSeen(new ArrayList<>(balances.values()));
		result.setUnread(unread);
		Map<String, String> kept = new LinkedHashMap<>();
		kept.put(KEY_UNREAD, lines(unread));
		kept.put(KEY_BALANCES, lines(result.getBalancesSeen()));
		kept.put(KEY_BALANCES_AT, String.valueOf(System.currentTimeMillis()));
		remember(userId, kept);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | read=" + result.getRead() + " added=" + result.getAdded() + " review=" + result.getReview());
		return result;
	}

	@Override
	public List<GmailPendingItemDto> pending() {
		return transactionDao.findPendingFromGmail(currentUser()).stream().map(row -> {
			GmailPendingItemDto dto = new GmailPendingItemDto();
			dto.setId(row.getId());
			dto.setKind(row.getKind());
			dto.setAmount(row.getAmount());
			dto.setDate(row.getOccurredOn());
			dto.setDescription(row.getDescription());
			dto.setAccount(WealthServiceConstants.TRANSACTION_UNASSIGNED.equals(row.getAccount()) ? "" : row.getAccount());
			return dto;
		}).toList();
	}

	@Override
	public boolean review(GmailReviewRequestDto request) {
		String userId = currentUser();
		String decision = request == null ? "" : String.valueOf(request.getDecision());
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()
				|| !(WealthServiceConstants.GMAIL_ACCEPT.equals(decision) || WealthServiceConstants.GMAIL_DISMISS.equals(decision))) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		boolean changed = transactionDao.setGmailReviewStatus(userId, request.getId(), WealthServiceConstants.GMAIL_ACCEPT.equals(decision) ? "accepted" : "dismissed");
		if (!changed) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
		return true;
	}

	// A bank mail that was not turned into a transaction, kept as its subject line. One-time-password, statement and sign-in mails are left out (never listed or kept); at most 10, no repeats.
	private static void noteUnread(List<String> unread, String subject) {
		if (subject == null || subject.isBlank() || unread.size() >= WealthServiceConstants.GMAIL_UNREAD_SHOWN) {
			return;
		}
		String line = subject.trim();
		String lower = line.toLowerCase(java.util.Locale.ROOT);
		if (lower.contains("otp") || lower.contains("one time") || lower.contains("one-time") || lower.contains("password") || lower.contains("statement") || lower.contains("verify")
				|| unread.contains(line)) {
			return;
		}
		unread.add(line.length() > WealthServiceConstants.GMAIL_UNREAD_LENGTH ? line.substring(0, WealthServiceConstants.GMAIL_UNREAD_LENGTH) : line);
	}

	// Reads the mails of old rows named after the bank's help text again and stores the real name; nothing else on the row changes. A mail that cannot be read is left for a later run.
	private void repairHelpTextNames(String userId, int slot, String baseUrl, String access) {
		int repaired = 0;
		for (String reference : transactionDao.findHelpTextReferences(userId, HELP_TEXT_REPAIR_MAX)) {
			String kept = reference.substring(WealthServiceConstants.GMAIL_REF_PREFIX.length());
			String id = kept.substring(kept.indexOf(':') + 1);
			if (!refOf(slot, id).equals(kept)) {
				continue;
			}
			try {
				GmailClient.Message mail = client.message(baseUrl, access, id);
				BankAlertParser.Alert alert = BankAlertParser.parse(mail.from(), mail.text(), java.time.LocalDate.now().toString());
				if (alert != null && transactionDao.replaceHelpTextName(userId, reference, alert.party())) {
					repaired++;
				}
			} catch (IllegalStateException e) {
				LOGGER.warn("An old alert mail could not be read again: " + e.getMessage());
			}
		}
		if (repaired > 0) {
			nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
			LOGGER.info("Names repaired from the alert mails: " + repaired);
		}
	}

	// One alert as a bank line for the import: the mail id is its reference. An alert dated more than a day ahead looks fake, and one without the last digits cannot be trusted; the import decides
	// the rest (a repeat, a duplicate of a transaction that is already there, or no doubt at all).
	private BankLineDto lineOf(String messageId, BankAlertParser.Alert alert, long receivedAt) {
		BankLineDto line = new BankLineDto();
		line.setRef(WealthServiceConstants.GMAIL_REF_PREFIX + messageId);
		line.setOccurredAt(receivedAt > 0 ? java.time.Instant.ofEpochMilli(receivedAt).toString() : null);
		line.setBank(alert.bank());
		line.setAccountDigits(alert.lastDigits());
		line.setDay(alert.date());
		line.setDescription(alert.party());
		line.setCategory(WealthServiceConstants.GMAIL_CATEGORY);
		line.setKind(alert.kind());
		line.setAmount(alert.amount());
		line.setDebit(!"income".equals(alert.kind()));
		line.setSure(!blank(alert.lastDigits()));
		line.setSuspicious(java.time.LocalDate.parse(alert.date()).isAfter(java.time.LocalDate.now().plusDays(1)));
		return line;
	}

	@Override
	public GmailStatusDto status() {
		return statusOf(currentUser());
	}

	@Override
	public GmailConnectUrlDto connectUrl(GmailConnectRequestDto request) {
		String methodName = "connectUrl";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		App app = requireApp();
		String redirect = redirect(request == null ? null : request.getRedirectUri());
		int slot = slotOf(request == null ? null : request.getSlot());
		// The other mailboxes join the first one, which holds the statement passwords and the timed read switch.
		if (slot > 1 && userDao.find(userId, WealthServiceConstants.GMAIL_USER) == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		long expires = System.currentTimeMillis() + Duration.ofMinutes(WealthServiceConstants.GMAIL_STATE_MINUTES).toMillis();
		GmailConnectUrlDto dto = new GmailConnectUrlDto();
		dto.setUrl(client.consentUrl(app.clientId(), redirect, cipher.encrypt(userId + STATE_SEPARATOR + expires + (slot == 1 ? "" : STATE_SEPARATOR + slot))));
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return dto;
	}

	@Override
	public GmailStatusDto connectFinish(GmailFinishRequestDto request) {
		String methodName = "connectFinish";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		if (request == null || blank(request.getCode()) || blank(request.getState()) || request.getCode().length() > WealthServiceConstants.GMAIL_CODE_MAX_LENGTH
				|| request.getState().length() > WealthServiceConstants.GMAIL_CODE_MAX_LENGTH) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		String redirect = redirect(request.getRedirectUri());
		App app = requireApp();
		int slot = stateSlot(userId, request.getState());
		if (slot == 0) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		if (slot > 1 && userDao.find(userId, WealthServiceConstants.GMAIL_USER) == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		GmailClient.Tokens tokens;
		String address;
		try {
			tokens = client.exchange(app.clientId(), app.clientSecret(), redirect, request.getCode());
			address = client.mailboxAddress(app.baseUrl(), tokens.accessToken());
		} catch (IllegalStateException e) {
			LOGGER.warn("Gmail connect failed: " + e.getMessage());
			throw new KarthiException(BaseError.GMAIL_CONNECT_FAILED);
		}
		// The same mailbox is never connected twice (its mail would be read twice).
		for (Mailbox other : mailboxes(userId)) {
			if (other.slot() != slot && address != null && address.equalsIgnoreCase(other.values().get("email"))) {
				throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
			}
		}
		if (slot > 1) {
			Map<String, String> own = new LinkedHashMap<>();
			own.put("refreshToken", tokens.refreshToken());
			own.put("email", address);
			WealthUserConnectionEntity extra = new WealthUserConnectionEntity();
			extra.setUserId(userId);
			extra.setProvider(providerOf(slot));
			extra.setCredentialEnc(cipher.encrypt(pack(own)));
			extra.setEnabled(true);
			userDao.upsert(extra);
			userDao.saveCheck(userId, providerOf(slot), OK);
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | mailbox " + slot);
			return statusOf(userId);
		}
		// Reconnecting keeps the saved statement passwords and the timed read settings (switch and both intervals).
		WealthUserConnectionEntity before = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		Map<String, String> kept = before == null ? new LinkedHashMap<>() : unpack(before.getCredentialEnc());
		Map<String, String> values = new LinkedHashMap<>();
		for (String key : credentialKeys(kept)) {
			if (!blank(kept.get(key))) {
				values.put(key, kept.get(key));
			}
		}
		for (String key : List.of(KEY_AUTO, KEY_INTERVAL, KEY_STATEMENT_INTERVAL)) {
			if (!blank(kept.get(key))) {
				values.put(key, kept.get(key));
			}
		}
		values.put("refreshToken", tokens.refreshToken());
		values.put("email", address);
		WealthUserConnectionEntity entity = new WealthUserConnectionEntity();
		entity.setUserId(userId);
		entity.setProvider(WealthServiceConstants.GMAIL_USER);
		entity.setCredentialEnc(cipher.encrypt(pack(values)));
		entity.setEnabled(true);
		userDao.upsert(entity);
		userDao.saveCheck(userId, WealthServiceConstants.GMAIL_USER, OK);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return statusOf(userId);
	}

	@Override
	public GmailStatusDto test() {
		return testSlot(1);
	}

	@Override
	public GmailStatusDto testMailbox(GmailMailboxRequestDto request) {
		return testSlot(slotOf(request == null ? null : request.getSlot()));
	}

	private GmailStatusDto testSlot(int slot) {
		String methodName = "test";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		String provider = providerOf(slot);
		WealthUserConnectionEntity row = userDao.find(userId, provider);
		if (row == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		App app = requireApp();
		String refresh = unpack(row.getCredentialEnc()).get("refreshToken");
		boolean worked = false;
		if (refresh != null && !refresh.isEmpty()) {
			try {
				client.mailboxAddress(app.baseUrl(), client.accessToken(app.clientId(), app.clientSecret(), refresh));
				worked = true;
			} catch (IllegalStateException e) {
				LOGGER.warn("Gmail test failed: " + e.getMessage());
			}
		}
		userDao.saveCheck(userId, provider, worked ? OK : FAILED);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | " + (worked ? OK : FAILED));
		return statusOf(userId);
	}

	@Override
	public boolean disconnect() {
		return disconnectSlot(1);
	}

	@Override
	public void endAccessAtGoogle() {
		String userId = currentUser();
		for (int slot = 1; slot <= WealthServiceConstants.GMAIL_MAILBOX_MAX; slot++) {
			WealthUserConnectionEntity row = userDao.find(userId, providerOf(slot));
			String refresh = row == null ? null : unpack(row.getCredentialEnc()).get("refreshToken");
			if (refresh != null && !refresh.isEmpty()) {
				client.revoke(refresh);
			}
		}
	}

	@Override
	public GmailStatusDto disconnectMailbox(GmailMailboxRequestDto request) {
		disconnectSlot(slotOf(request == null ? null : request.getSlot()));
		return statusOf(currentUser());
	}

	private boolean disconnectSlot(int slot) {
		String methodName = "disconnect";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = currentUser();
		String provider = providerOf(slot);
		WealthUserConnectionEntity row = userDao.find(userId, provider);
		if (row == null) {
			return true;
		}
		Map<String, String> values = unpack(row.getCredentialEnc());
		String refresh = values.get("refreshToken");
		if (refresh != null && !refresh.isEmpty()) {
			client.revoke(refresh);
		}
		if (slot > 1) {
			userDao.delete(userId, provider);
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | mailbox " + slot);
			return true;
		}
		// Disconnecting takes Gmail away, not the saved statement passwords: they stay (encrypted) for the next connection. With none saved, and no other mailbox connected, the row is removed as before.
		Map<String, String> passwords = new LinkedHashMap<>();
		for (String key : credentialKeys(values)) {
			if (!blank(values.get(key))) {
				passwords.put(key, values.get(key));
			}
		}
		boolean others = mailboxes(userId).stream().anyMatch(box -> box.slot() != 1);
		if (passwords.isEmpty() && !others) {
			userDao.delete(userId, provider);
		} else {
			// The first row also carries the user's own settings for the other mailboxes, so with others connected it stays on (without its token).
			Map<String, String> kept = new LinkedHashMap<>(passwords);
			if (others) {
				for (String key : List.of(KEY_AUTO, KEY_INTERVAL, KEY_STATEMENT_INTERVAL)) {
					if (!blank(values.get(key))) {
						kept.put(key, values.get(key));
					}
				}
			}
			WealthUserConnectionEntity entity = new WealthUserConnectionEntity();
			entity.setUserId(userId);
			entity.setProvider(provider);
			entity.setCredentialEnc(cipher.encrypt(pack(kept)));
			entity.setEnabled(others);
			userDao.upsert(entity);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return true;
	}

	// ---- the user's mailboxes: the first is GMAIL_USER, the others GMAIL_USER-2 to GMAIL_USER-5 (one row each, with its own token and address) ----

	private record Mailbox(int slot, String provider, WealthUserConnectionEntity row, Map<String, String> values) {
	}

	private static String providerOf(int slot) {
		return slot == 1 ? WealthServiceConstants.GMAIL_USER : WealthServiceConstants.GMAIL_USER + "-" + slot;
	}

	// The slot asked for (1 to the limit); left out means the first.
	private static int slotOf(Integer asked) {
		int slot = asked == null ? 1 : asked;
		if (slot < 1 || slot > WealthServiceConstants.GMAIL_MAILBOX_MAX) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		return slot;
	}

	// The mailboxes that are connected: an enabled row with a saved token, first to last.
	private List<Mailbox> mailboxes(String userId) {
		List<Mailbox> boxes = new ArrayList<>();
		for (int slot = 1; slot <= WealthServiceConstants.GMAIL_MAILBOX_MAX; slot++) {
			WealthUserConnectionEntity row = userDao.find(userId, providerOf(slot));
			if (row == null || !row.isEnabled()) {
				continue;
			}
			Map<String, String> values = unpack(row.getCredentialEnc());
			if (!blank(values.get("refreshToken"))) {
				boxes.add(new Mailbox(slot, providerOf(slot), row, values));
			}
		}
		return boxes;
	}

	@Override
	public List<GmailClient.RawMail> readJobAlertMails(String userId, int max) {
		if (userDao.find(userId, WealthServiceConstants.GMAIL_USER) == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONNECTED);
		}
		App app = requireApp();
		List<GmailClient.RawMail> mails = new ArrayList<>();
		int failed = 0;
		List<Mailbox> boxes = mailboxes(userId);
		for (Mailbox box : boxes) {
			try {
				String access = client.accessToken(app.clientId(), app.clientSecret(), box.values().get("refreshToken"));
				for (String id : client.messageIds(app.baseUrl(), access, WealthServiceConstants.JOB_ALERT_MAIL_QUERY, max)) {
					if (mails.size() >= max) {
						break;
					}
					mails.add(client.rawMessage(app.baseUrl(), access, id));
				}
			} catch (IllegalStateException e) {
				LOGGER.warn("Gmail job alert read failed: " + e.getMessage());
				failed++;
			}
		}
		if (boxes.isEmpty() || failed == boxes.size()) {
			throw new KarthiException(BaseError.GMAIL_FETCH_FAILED);
		}
		return mails;
	}

	// A mail kept with a statement is "id" for the first mailbox and "slot:id" for the others, so it can be fetched again with the right token.
	private static String refOf(int slot, String id) {
		return slot == 1 ? id : slot + ":" + id;
	}

	private static int refSlot(String ref) {
		int colon = ref == null ? -1 : ref.indexOf(':');
		if (colon <= 0) {
			return 1;
		}
		try {
			int slot = Integer.parseInt(ref.substring(0, colon));
			return slot >= 1 && slot <= WealthServiceConstants.GMAIL_MAILBOX_MAX ? slot : 1;
		} catch (NumberFormatException e) {
			return 1;
		}
	}

	private static String rawId(String ref) {
		int colon = ref == null ? -1 : ref.indexOf(':');
		return colon <= 0 ? ref : ref.substring(colon + 1);
	}

	// The connected mailbox a kept mail reference belongs to; null when that mailbox is no longer connected.
	private Mailbox mailboxOf(String userId, String mailRef) {
		int slot = refSlot(mailRef);
		return mailboxes(userId).stream().filter(box -> box.slot() == slot).findFirst().orElse(null);
	}

	@Override
	public GmailStatusDto appSave(GmailAppSaveRequestDto request) {
		String methodName = "appSave";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_CONNECTIONS);
		if (request == null) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		String clientId = request.getClientId() == null ? "" : request.getClientId().trim();
		String secret = request.getClientSecret() == null ? "" : request.getClientSecret().trim();
		if (tooLongOrControl(clientId) || (!secret.isEmpty() && tooLongOrControl(secret))) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		WealthCommonConnectionEntity saved = commonDao.find(WealthServiceConstants.GMAIL_APP);
		Map<String, String> before = saved == null ? new LinkedHashMap<>() : unpack(saved.getCredentialEnc());
		if (clientId.isEmpty()) {
			clientId = before.getOrDefault("clientId", "");
		}
		if (secret.isEmpty()) {
			secret = before.getOrDefault("clientSecret", "");
		}
		if (clientId.isEmpty() || secret.isEmpty()) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		Map<String, String> values = new LinkedHashMap<>();
		values.put("clientId", clientId);
		values.put("clientSecret", secret);
		values.put(KEY_STATEMENT_DAYS, limited(request.getStatementDays(), before.get(KEY_STATEMENT_DAYS), WealthServiceConstants.GMAIL_DAYS_MIN, WealthServiceConstants.GMAIL_DAYS_MAX));
		values.put(KEY_STATEMENT_MAX, limited(request.getStatementMax(), before.get(KEY_STATEMENT_MAX), WealthServiceConstants.GMAIL_MAILS_MIN, WealthServiceConstants.GMAIL_MAILS_MAX));
		values.put(KEY_ALERT_DAYS, limited(request.getAlertDays(), before.get(KEY_ALERT_DAYS), WealthServiceConstants.GMAIL_DAYS_MIN, WealthServiceConstants.GMAIL_DAYS_MAX));
		WealthCommonConnectionEntity entity = new WealthCommonConnectionEntity();
		entity.setProvider(WealthServiceConstants.GMAIL_APP);
		entity.setCredentialEnc(cipher.encrypt(pack(values)));
		entity.setKeyHint(clientId.length() > WealthServiceConstants.KEY_HINT_LENGTH ? clientId.substring(clientId.length() - WealthServiceConstants.KEY_HINT_LENGTH) : "");
		commonDao.upsert(entity);
		switchService(true);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return statusOf(currentUser());
	}

	@Override
	public boolean appRemove() {
		String methodName = "appRemove";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_CONNECTIONS);
		commonDao.delete(WealthServiceConstants.GMAIL_APP);
		switchService(false);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return true;
	}

	// The main row (the API config) is the on/off switch for the whole service; it is created if the migration's row is missing.
	private void switchService(boolean on) {
		WealthConnectionEntity row = mainRow();
		if (row == null) {
			row = new WealthConnectionEntity();
			row.setProvider(WealthServiceConstants.GMAIL_APP);
			row.setLabel(GMAIL_LABEL);
			row.setBaseUrl(GMAIL_ADDRESS);
			row.setPriority(1);
		}
		row.setEnabled(on);
		row.setCredentialEnc(null);
		row.setKeyHint(null);
		row.setCredentialExtraEnc(null);
		connectionDao.upsert(row);
	}

	private WealthConnectionEntity mainRow() {
		return connectionDao.findAll().stream().filter(row -> WealthServiceConstants.GMAIL_APP.equals(row.getProvider())).findFirst().orElse(null);
	}

	// The Google client when the service is on and both values can be read; otherwise null.
	private App app() {
		WealthConnectionEntity main = mainRow();
		WealthCommonConnectionEntity common = commonDao.find(WealthServiceConstants.GMAIL_APP);
		if (main == null || !main.isEnabled() || common == null) {
			return null;
		}
		Map<String, String> values = unpack(common.getCredentialEnc());
		String id = values.get("clientId");
		String secret = values.get("clientSecret");
		return blank(id) || blank(secret) ? null : new App(id, secret, main.getBaseUrl(), number(values.get(KEY_STATEMENT_DAYS), WealthServiceConstants.GMAIL_STATEMENT_DAYS_DEFAULT,
				WealthServiceConstants.GMAIL_DAYS_MIN, WealthServiceConstants.GMAIL_DAYS_MAX),
				number(values.get(KEY_STATEMENT_MAX), WealthServiceConstants.GMAIL_STATEMENT_MAX_DEFAULT, WealthServiceConstants.GMAIL_MAILS_MIN, WealthServiceConstants.GMAIL_MAILS_MAX),
				number(values.get(KEY_ALERT_DAYS), WealthServiceConstants.GMAIL_ALERT_DAYS_DEFAULT, WealthServiceConstants.GMAIL_DAYS_MIN, WealthServiceConstants.GMAIL_DAYS_MAX));
	}

	// The number sent, else the one already saved, as text; outside the limits is refused.
	private static String limited(Integer sent, String saved, int min, int max) {
		if (sent == null) {
			return saved == null ? "" : saved;
		}
		if (sent < min || sent > max) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		return String.valueOf(sent);
	}

	// The saved statement password keys: PAN, date of birth, name letters and every extra password the user added.
	private static List<String> credentialKeys(Map<String, String> values) {
		List<String> keys = new ArrayList<>(List.of(KEY_PAN, KEY_DOB, KEY_NAME));
		values.keySet().stream().filter(k -> k.startsWith(KEY_CRED)).forEach(keys::add);
		return keys;
	}

	// The first characters of a saved value and dots, so an admin can recognise it without seeing it.
	private static String maskedStart(String value) {
		int shown = Math.min(8, Math.max(0, value.length() / 3));
		return value.substring(0, shown) + "••••••••";
	}

	// A saved number inside its limits; missing, unreadable or outside gives the default.
	private static int number(String saved, int fallback, int min, int max) {
		try {
			int value = Integer.parseInt(saved == null ? "" : saved.trim());
			return value < min || value > max ? fallback : value;
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private App requireApp() {
		App app = app();
		if (app == null) {
			throw new KarthiException(BaseError.GMAIL_NOT_CONFIGURED);
		}
		return app;
	}

	private GmailStatusDto statusOf(String userId) {
		GmailStatusDto dto = new GmailStatusDto();
		App configured = app();
		dto.setAppConfigured(configured != null);
		if (configured != null) {
			dto.setStatementDays(configured.statementDays());
			dto.setStatementMax(configured.statementMax());
			dto.setAlertDays(configured.alertDays());
			try {
				requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_CONNECTIONS);
				dto.setClientIdMasked(maskedStart(configured.clientId()));
			} catch (KarthiException e) {
				dto.setClientIdMasked(null);
			}
		}
		WealthUserConnectionEntity row = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
		List<Mailbox> boxes = mailboxes(userId);
		dto.setMaxMailboxes(WealthServiceConstants.GMAIL_MAILBOX_MAX);
		for (Mailbox box : boxes) {
			GmailMailboxDto one = new GmailMailboxDto();
			one.setSlot(box.slot());
			one.setEmail(mask(box.values().get("email")));
			one.setStatus(box.row().getLastStatus());
			one.setCheckedAt(box.row().getLastCheckedAt());
			dto.getMailboxes().add(one);
		}
		if (row != null && row.isEnabled()) {
			dto.setConnected(!boxes.isEmpty());
			Map<String, String> values = unpack(row.getCredentialEnc());
			dto.setEmail(boxes.isEmpty() ? "" : mask(boxes.get(0).values().get("email")));
			dto.setStatementPasswordsSet(!blank(values.get(KEY_PAN)) || !blank(values.get(KEY_DOB)) || values.keySet().stream().anyMatch(k -> k.startsWith(KEY_CRED)));
			values.keySet().stream().filter(k -> k.startsWith(KEY_CRED)).forEach(k -> dto.getExtraLabels().add(k.substring(KEY_CRED.length())));
			dto.setPanSaved(!blank(values.get(KEY_PAN)));
			dto.setDobSaved(!blank(values.get(KEY_DOB)));
			dto.setNameSaved(!blank(values.get(KEY_NAME)));
			dto.setLastUnread(unlines(values.get(KEY_UNREAD)));
			dto.setLastBalances(unlines(values.get(KEY_BALANCES)));
			dto.setLastBalancesAt(at(values.get(KEY_BALANCES_AT)));
			dto.setLastFigures(unlines(values.get(KEY_FIGURES)));
			dto.setLastFiguresAt(at(values.get(KEY_FIGURES_AT)));
			dto.setLastStatementsOpened(count(values.get(KEY_OPENED)));
			dto.setLastStatementsLocked(count(values.get(KEY_LOCKED)));
			dto.setStatus(boxes.isEmpty() ? row.getLastStatus() : boxes.get(0).row().getLastStatus());
			dto.setCheckedAt(boxes.isEmpty() ? row.getLastCheckedAt() : boxes.get(0).row().getLastCheckedAt());
			dto.setAutoFetch("true".equals(values.get(KEY_AUTO)));
			dto.setIntervalMinutes(intervalOf(values));
			dto.setStatementIntervalMinutes(statementIntervalOf(values));
		}
		dto.setIntervalOptions(new ArrayList<>(jobs.current().minutes()));
		dto.setStatementIntervalOptions(new ArrayList<>(jobs.current().statementMinutes()));
		dto.setJobOn(jobs.current().enabled());
		return dto;
	}

	// The state carries the user and an expiry, encrypted, so it cannot be made or changed outside the server. It is only valid for the user it was made for.
	// Returns the mailbox slot the state was made for (1 when it names none), or 0 when it is not this user's, has expired or cannot be read.
	private int stateSlot(String userId, String state) {
		String plain = cipher.decrypt(state);
		if (plain == null) {
			return 0;
		}
		String[] parts = plain.split(Pattern.quote(STATE_SEPARATOR));
		if (parts.length < 2 || parts.length > 3 || !parts[0].equals(userId)) {
			return 0;
		}
		try {
			if (System.currentTimeMillis() > Long.parseLong(parts[1])) {
				return 0;
			}
			int slot = parts.length == 3 ? Integer.parseInt(parts[2]) : 1;
			return slot >= 1 && slot <= WealthServiceConstants.GMAIL_MAILBOX_MAX ? slot : 0;
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	// https, or http on this machine; the UI callback path, with no query, fragment or login part. Google itself only accepts an address registered on the client.
	private String redirect(String value) {
		String uri = value == null ? "" : value.trim();
		if (uri.isEmpty() || uri.length() > WealthServiceConstants.GMAIL_REDIRECT_MAX_LENGTH || CONTROL.matcher(uri).find()) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		try {
			URI parsed = new URI(uri);
			String host = parsed.getHost();
			boolean local = "localhost".equals(host) || "127.0.0.1".equals(host);
			boolean secure = "https".equals(parsed.getScheme()) || ("http".equals(parsed.getScheme()) && local);
			if (!secure || host == null || parsed.getRawQuery() != null || parsed.getRawFragment() != null || parsed.getRawUserInfo() != null
					|| !WealthServiceConstants.GMAIL_CALLBACK_PATH.equals(parsed.getPath())) {
				throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
			}
		} catch (URISyntaxException e) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		return uri;
	}

	private String currentUser() {
		String userId = RequestHeaderUtil.getUserId();
		if (blank(userId)) {
			throw new KarthiException(BaseError.GMAIL_REQUEST_INVALID);
		}
		return userId;
	}

	// What a read found replaces what the last one kept, in the user's own connection row (the same encrypted block as the token; no table of its own). Read again just before
	// the write so a change made meanwhile (a saved PAN) is not lost. A failure here never fails the read.
	private void remember(String userId, Map<String, String> kept) {
		try {
			WealthUserConnectionEntity current = userDao.find(userId, WealthServiceConstants.GMAIL_USER);
			if (current == null) {
				return;
			}
			Map<String, String> values = unpack(current.getCredentialEnc());
			values.putAll(kept);
			userDao.saveCredential(userId, WealthServiceConstants.GMAIL_USER, cipher.encrypt(pack(values)));
		} catch (RuntimeException e) {
			LOGGER.warn("What was read could not be kept (" + e.getClass().getSimpleName() + ")");
		}
	}

	// At most 40 lines of at most 200 characters, one per line.
	private static String lines(List<String> list) {
		List<String> kept = new ArrayList<>();
		for (String line : list == null ? List.<String>of() : list) {
			if (kept.size() < KEPT_LINES_MAX && line != null && !line.isBlank()) {
				kept.add(line.replace('\n', ' ').length() > KEPT_LINE_LENGTH ? line.replace('\n', ' ').substring(0, KEPT_LINE_LENGTH) : line.replace('\n', ' '));
			}
		}
		return String.join("\n", kept);
	}

	private static List<String> unlines(String text) {
		return blank(text) ? new ArrayList<>() : new ArrayList<>(List.of(text.split("\n")));
	}

	private static java.sql.Timestamp at(String millis) {
		try {
			return blank(millis) ? null : new java.sql.Timestamp(Long.parseLong(millis));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static int count(String text) {
		try {
			return blank(text) ? 0 : Integer.parseInt(text);
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	// The values kept together as one encrypted block (JSON); empty when there is none or it cannot be read.
	private Map<String, String> unpack(String stored) {
		return readJson(cipher.decrypt(stored));
	}

	// A JSON object of text to text; empty when there is none or it cannot be read.
	private Map<String, String> readJson(String json) {
		if (blank(json)) {
			return new LinkedHashMap<>();
		}
		try {
			return MAPPER.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {
			});
		} catch (IOException e) {
			return new LinkedHashMap<>();
		}
	}

	private String pack(Map<String, String> values) {
		try {
			return MAPPER.writeValueAsString(values);
		} catch (IOException e) {
			throw new IllegalStateException("The connection could not be saved");
		}
	}

	// k***@gmail.com: enough to recognise the mailbox, never the whole address.
	private static String mask(String email) {
		int at = email == null ? -1 : email.indexOf('@');
		return at < 1 ? "" : email.charAt(0) + "***" + email.substring(at);
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
	}

	private static boolean tooLongOrControl(String value) {
		return value.length() > WealthServiceConstants.GMAIL_VALUE_MAX_LENGTH || CONTROL.matcher(value).find();
	}
}

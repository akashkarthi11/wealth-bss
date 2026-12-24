package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthTransactionDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfTransactionsService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.CachedValueDto;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.transaction.TransactionCreateRequestDto;
import com.wealth.common.model.dto.transaction.TransactionDto;
import com.wealth.common.model.dto.transaction.TransactionPageDto;
import com.wealth.common.model.dto.transaction.TransactionPageRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class TransactionsServiceImple implements IfTransactionsService {

	private static final KarthiLogger LOGGER = new KarthiLogger(TransactionsServiceImple.class);
	private static final Pattern ID_SHAPE = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
	private static final Pattern CURSOR = Pattern.compile("^\\[\"(\\d{4}-\\d{2}-\\d{2})\",\"(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{6}Z)\",\"([0-9a-fA-F-]{36})\"\\]$");

	private static final List<String> SUMMARY_DIMENSIONS = List.of("total", "account", "kind", "day", "month", "category", "categorymonth");
	private static final java.util.concurrent.ExecutorService SUMMARY_EXECUTOR = java.util.concurrent.Executors.newFixedThreadPool(SUMMARY_DIMENSIONS.size(), runnable -> {
		Thread thread = new Thread(runnable, "summary-read");
		thread.setDaemon(true);
		return thread;
	});

	private final IfWealthTransactionDao transactionDao;
	private final IfWealthAccountDao accountDao;
	private final IfNexusReadService nexusReadService;

	public TransactionsServiceImple(IfWealthTransactionDao transactionDao, IfWealthAccountDao accountDao, IfNexusReadService nexusReadService) {
		this.transactionDao = transactionDao;
		this.accountDao = accountDao;
		this.nexusReadService = nexusReadService;
	}

	// Only the first page without filters is cached (the nexus refreshes it when it is older than the refresh time, rules 10); later pages and filtered lists always read the table.
	@Override
	public TransactionPageDto list(TransactionPageRequestDto request) {
		String methodName = "list";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		PaginationDto page = pageOf(request);
		boolean first = page.getCursorId() == null && page.getKind() == null && page.getCategory() == null && !page.isUncategorised() && page.getAccountId() == null && page.getFromDay() == null && page.getToDay() == null
				&& page.getSearchText() == null && page.getPageSize() == WealthServiceConstants.TRANSACTIONS_PAGE_DEFAULT;
		TransactionPageDto result = first ? stamp(nexusReadService.read(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, TransactionPageDto.class, this::firstPage)) : read(page);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + result.getItems().size());
		return result;
	}

	@Override
	public com.wealth.common.model.dto.transaction.TransactionSummaryDto summary(TransactionPageRequestDto request) {
		String methodName = "summary";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		PaginationDto page = pageOf(request);
		// the dashboard is the heaviest read: kept per user and filters for a few minutes, and dropped whenever the user's transactions change (evict of the transactions read)
		String variant = String.join("|", String.valueOf(page.getKind()), String.valueOf(page.getAccountId()), String.valueOf(page.getFromDay()), String.valueOf(page.getToDay()),
				String.valueOf(page.getSearchText()));
		com.wealth.common.model.dto.transaction.TransactionSummaryDto result = nexusReadService.remember(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, "summary|" + variant,
				java.time.Duration.ofSeconds(WealthServiceConstants.NEXUS_MEMO_SUMMARY_SECONDS), new com.fasterxml.jackson.core.type.TypeReference<com.wealth.common.model.dto.transaction.TransactionSummaryDto>() {
				}, () -> buildSummary(page));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | count=" + result.getCount());
		return result;
	}

	private com.wealth.common.model.dto.transaction.TransactionSummaryDto buildSummary(PaginationDto page) {
		com.wealth.common.model.dto.transaction.TransactionSummaryDto result = new com.wealth.common.model.dto.transaction.TransactionSummaryDto();
		// the seven reads are independent: they run side by side, so the call costs one database trip, not seven (rules 12)
		java.util.Map<String, java.util.concurrent.CompletableFuture<List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto>>> reads = new java.util.HashMap<>();
		for (String dimension : SUMMARY_DIMENSIONS) {
			reads.put(dimension, java.util.concurrent.CompletableFuture.supplyAsync(() -> transactionDao.summaryBy(page, dimension), SUMMARY_EXECUTOR));
		}
		List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> total = summaryRead(reads, "total");
		if (!total.isEmpty() && total.get(0).getIncoming() != null) {
			result.setIncoming(total.get(0).getIncoming().setScale(2, RoundingMode.HALF_UP));
			result.setOutgoing(total.get(0).getOutgoing().setScale(2, RoundingMode.HALF_UP));
			result.setCount(total.get(0).getCount());
		}
		result.setNet(result.getIncoming().subtract(result.getOutgoing()));
		result.setByAccount(round(summaryRead(reads, "account")));
		result.setByKind(round(summaryRead(reads, "kind")));
		result.setByDay(round(summaryRead(reads, "day")));
		List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> months = new java.util.ArrayList<>(round(summaryRead(reads, "month")));
		java.util.Collections.reverse(months);
		result.setByMonth(months);
		List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> categories = round(summaryRead(reads, "category"));
		addTrend(categories, months, summaryRead(reads, "categorymonth"));
		result.setByCategory(categories);
		return result;
	}

	// A failed read ends the call with its own error, as it did when the reads ran one after another.
	private static List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> summaryRead(
			java.util.Map<String, java.util.concurrent.CompletableFuture<List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto>>> reads, String dimension) {
		try {
			return reads.get(dimension).join();
		} catch (java.util.concurrent.CompletionException e) {
			if (e.getCause() instanceof RuntimeException cause) {
				throw cause;
			}
			throw e;
		}
	}

	// Each listed category gets its amount in every month of the chart (oldest first): income for an income category, money out otherwise; 0 where it had none.
	private static void addTrend(List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> categories, List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> months,
			List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> cells) {
		java.util.Map<String, java.math.BigDecimal> by = new java.util.HashMap<>();
		for (com.wealth.common.model.dto.transaction.TransactionSummaryItemDto cell : cells) {
			by.put(cell.getLabel().trim().toLowerCase() + "\u001f" + cell.getKind() + "\u001f" + cell.getPeriod(), "income".equals(cell.getKind()) ? cell.getIncoming() : cell.getOutgoing());
		}
		for (com.wealth.common.model.dto.transaction.TransactionSummaryItemDto category : categories) {
			List<java.math.BigDecimal> trend = new java.util.ArrayList<>();
			for (com.wealth.common.model.dto.transaction.TransactionSummaryItemDto month : months) {
				trend.add(by.getOrDefault(category.getLabel().trim().toLowerCase() + "\u001f" + category.getKind() + "\u001f" + month.getLabel(), java.math.BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
			}
			category.setTrend(trend);
		}
	}

	private static List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> round(List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> items) {
		items.forEach(item -> {
			item.setIncoming(item.getIncoming().setScale(2, RoundingMode.HALF_UP));
			item.setOutgoing(item.getOutgoing().setScale(2, RoundingMode.HALF_UP));
		});
		return items;
	}

	@Override
	public TransactionPageDto refresh() {
		return stamp(nexusReadService.hardRefresh(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, TransactionPageDto.class, this::firstPage));
	}

	private TransactionPageDto firstPage() {
		return read(pageOf(null));
	}

	private TransactionPageDto stamp(CachedValueDto<TransactionPageDto> cached) {
		TransactionPageDto page = cached.getData();
		page.setFetchedAt(cached.getFetchedAt());
		page.setStale(cached.isStale());
		return page;
	}

	private TransactionPageDto read(PaginationDto page) {
		List<WealthTransactionEntity> rows = transactionDao.findPage(page);
		TransactionPageDto result = new TransactionPageDto();
		for (WealthTransactionEntity row : rows) {
			result.getItems().add(toDto(row, row.getAccount()));
		}
		if (rows.size() == page.getPageSize()) {
			WealthTransactionEntity last = rows.get(rows.size() - 1);
			String key = "[\"" + last.getOccurredOn() + "\",\"" + last.getCreatedKey() + "\",\"" + last.getId() + "\"]";
			result.setNextCursor(Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(StandardCharsets.UTF_8)));
		}
		return result;
	}

	// The request, checked and turned into the query: a filter that was not asked for stays null.
	private PaginationDto pageOf(TransactionPageRequestDto request) {
		TransactionPageRequestDto asked = request == null ? new TransactionPageRequestDto() : request;
		int size = asked.getSize() == null ? WealthServiceConstants.TRANSACTIONS_PAGE_DEFAULT : asked.getSize();
		String kind = blankToNull(asked.getKind());
		String category = blankToNull(asked.getCategory());
		String accountId = blankToNull(asked.getAccountId());
		String from = blankToNull(asked.getFrom());
		String to = blankToNull(asked.getTo());
		String q = blankToNull(asked.getQ());
		if (size < 1 || size > WealthServiceConstants.TRANSACTIONS_PAGE_MAX || (kind != null && !WealthServiceConstants.TRANSACTION_KINDS.contains(kind))
				|| (accountId != null && !ID_SHAPE.matcher(accountId).matches()) || !validDay(from) || !validDay(to) || (from != null && to != null && from.compareTo(to) > 0)
				|| (q != null && q.length() > WealthServiceConstants.TRANSACTION_SEARCH_MAX_LENGTH) || (category != null && category.length() > WealthServiceConstants.TRANSACTION_CATEGORY_MAX_LENGTH)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		PaginationDto page = new PaginationDto();
		page.setUserId(RequestHeaderUtil.getUserId());
		page.setPageSize(size);
		page.setKind(kind);
		page.setCategory(category);
		page.setUncategorised(Boolean.TRUE.equals(asked.getUncategorised()));
		page.setAccountId(accountId);
		page.setFromDay(from);
		page.setToDay(to);
		page.setSearchText(q);
		String cursor = blankToNull(asked.getCursor());
		if (cursor != null) {
			Matcher matcher;
			try {
				matcher = CURSOR.matcher(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
			} catch (IllegalArgumentException e) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			if (!matcher.matches()) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			page.setCursorDay(matcher.group(1));
			page.setCursorCreated(matcher.group(2));
			page.setCursorId(matcher.group(3));
		}
		return page;
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}

	private static boolean validDay(String day) {
		if (day == null) {
			return true;
		}
		try {
			return day.matches(WealthServiceConstants.DAY_PATTERN) && LocalDate.parse(day).toString().equals(day);
		} catch (RuntimeException e) {
			return false;
		}
	}

	@Override
	public TransactionDto create(TransactionCreateRequestDto request) {
		String methodName = "create";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String kind = request.getKind() == null ? "" : request.getKind().trim();
		String category = cut(request.getCategory(), WealthServiceConstants.TRANSACTION_CATEGORY_MAX_LENGTH);
		BigDecimal amount = request.getAmount();
		String date = request.getDate() == null ? "" : request.getDate().trim();
		if (!WealthServiceConstants.TRANSACTION_KINDS.contains(kind) || category.isEmpty() || amount == null || amount.signum() <= 0
				|| amount.doubleValue() > WealthServiceConstants.TRANSACTION_AMOUNT_MAX || !validDay(date) || date.isEmpty()) {
			throw new KarthiException(BaseError.TRANSACTION_INVALID);
		}
		String userId = RequestHeaderUtil.getUserId();
		WealthAccountEntity account = null;
		String accountId = blankToNull(request.getAccountId());
		if (accountId != null) {
			PaginationDto lookup = new PaginationDto();
			lookup.setUserId(userId);
			lookup.setId(accountId);
			account = ID_SHAPE.matcher(accountId).matches() ? accountDao.findById(lookup) : null;
			if (account == null) {
				throw new KarthiException(BaseError.TRANSACTION_ACCOUNT_INVALID);
			}
		} else if (blankToNull(request.getAccount()) != null) {
			String found = transactionDao.findAccountIdByName(userId, cut(request.getAccount(), WealthServiceConstants.ACCOUNT_TEXT_MAX_LENGTH));
			if (found != null) {
				PaginationDto lookup = new PaginationDto();
				lookup.setUserId(userId);
				lookup.setId(found);
				account = accountDao.findById(lookup);
			}
		}
		WealthTransactionEntity entity = new WealthTransactionEntity();
		entity.setUserId(userId);
		entity.setKind(kind);
		entity.setCategory(category);
		entity.setDescription(request.getDescription() == null ? "" : cut(request.getDescription(), WealthServiceConstants.TRANSACTION_DESCRIPTION_MAX_LENGTH));
		entity.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
		entity.setAccountId(account == null ? null : account.getId());
		entity.setOccurredOn(date);
		String reference = cut(request.getExternalRef(), WealthServiceConstants.TRANSACTION_REFERENCE_MAX_LENGTH);
		entity.setExternalRef(reference.isEmpty() ? null : reference);
		// Typed in by the owner, so it needs no review: it counts at once.
		entity.setReviewStatus(WealthServiceConstants.REVIEW_ACCEPTED);
		WealthTransactionEntity saved = transactionDao.insert(entity);
		if (saved == null) {
			throw new KarthiException(BaseError.TRANSACTION_REFERENCE_EXISTS);
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return toDto(saved, label(account));
	}

	@Override
	public Boolean delete(IdRequestDto request) {
		String methodName = "delete";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		boolean removed = transactionDao.delete(userId, request.getId());
		if (removed) {
			nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | removed=" + removed);
		return removed;
	}

	private static String cut(String value, int max) {
		String text = value == null ? "" : value.trim();
		return text.length() > max ? text.substring(0, max) : text;
	}

	// The account as the list shows it: its name and last digits, or Unassigned.
	private static String label(WealthAccountEntity account) {
		if (account == null) {
			return WealthServiceConstants.TRANSACTION_UNASSIGNED;
		}
		String digits = account.getMaskedIdentifier() == null ? "" : " " + account.getMaskedIdentifier();
		return (account.getAccountName() + digits).trim();
	}

	private static TransactionDto toDto(WealthTransactionEntity row, String account) {
		TransactionDto dto = new TransactionDto();
		dto.setId(row.getId());
		dto.setKind(row.getKind());
		dto.setCategory(row.getCategory());
		dto.setDescription(row.getDescription());
		dto.setAmount(row.getAmount());
		dto.setAccountId(row.getAccountId());
		dto.setAccount(account);
		dto.setOccurredOn(row.getOccurredOn());
		dto.setOccurredAt(row.getOccurredAt() == null ? null : row.getOccurredAt().toInstant().toString());
		dto.setExternalRef(row.getExternalRef());
		dto.setReviewStatus(row.getReviewStatus());
		dto.setSplitPeople(row.getSplitPeople());
		dto.setSplitStatus(row.getSplitStatus());
		dto.setSplitMode(row.getSplitMode());
		dto.setDuplicateOf(row.getDuplicateOf());
		dto.setInactive(row.isInactive());
		return dto;
	}
}

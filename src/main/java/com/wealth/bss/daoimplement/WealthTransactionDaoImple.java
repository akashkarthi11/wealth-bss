package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthTransactionDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.config.PayeeKey;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.CategoryQueryConstants;
import com.wealth.bss.query.QueryConstants;
import com.wealth.common.logger.KarthiLogger;

@Repository
public class WealthTransactionDaoImple extends WealthBaseDaoImple implements IfWealthTransactionDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthTransactionDaoImple.class);

	public WealthTransactionDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	private static String text(String value) {
		return value == null ? "" : value;
	}

	// A change to a transaction that moves an account's balance writes the balance row for it (an estimate made from transactions), in the same database transaction as the change.
	private void writeBalance(String userId, String transactionId, boolean removing) {
		jdbcTemplate.queryForList(QueryConstants.LOCK_BALANCE_OF_TRANSACTION, transactionId, userId);
		jdbcTemplate.update(QueryConstants.WRITE_BALANCE_FOR_TRANSACTION, (removing ? "Transaction removed [txn:" : "Transaction added [txn:") + transactionId + "]", removing, userId, transactionId);
	}

	// A new expense on an account records the account's matching automatic offers as expected earnings, in the same database transaction.
	private void applyOffers(String userId, String transactionId) {
		jdbcTemplate.update(QueryConstants.APPLY_OFFERS_TO_TRANSACTION, transactionId, userId);
	}

	// The search words are matched as text: the characters LIKE treats as wildcards are escaped.
	private static String like(String searchText) {
		return text(searchText).isEmpty() ? "" : "%" + searchText.toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
	}

	// "Travel" also matches "Travel / stay": the sub-categories of a category are those named "<category> / ...", with LIKE's wildcards escaped.
	private static String subCategories(String category) {
		return text(category).isEmpty() ? "" : category.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + " / %";
	}

	@Override
	public List<WealthTransactionEntity> findPage(PaginationDto page) {
		String methodName = "findPage";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String q = text(page.getSearchText());
		List<WealthTransactionEntity> rows = jdbcTemplate.query(QueryConstants.FIND_TRANSACTION_PAGE, new BeanPropertyRowMapper<>(WealthTransactionEntity.class), page.getUserId(),
				text(page.getKind()), text(page.getKind()), text(page.getCategory()), text(page.getCategory()), subCategories(page.getCategory()), page.isUncategorised() ? "1" : "", text(page.getAccountId()), text(page.getAccountId()), text(page.getFromDay()), text(page.getFromDay()), text(page.getToDay()),
				text(page.getToDay()), q, like(q), text(page.getCursorDay()), text(page.getCursorDay()), text(page.getCursorCreated()), text(page.getCursorId()), page.getPageSize());
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	public String findAccountIdByName(String userId, String name) {
		List<String> ids = jdbcTemplate.queryForList(QueryConstants.FIND_ACCOUNT_ID_BY_NAME, String.class, userId, name, name, name);
		return ids.isEmpty() ? null : ids.get(0);
	}

	@Override
	@Transactional
	public WealthTransactionEntity insert(WealthTransactionEntity entity) {
		String methodName = "insert";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(entity);
		List<WealthTransactionEntity> rows = jdbcTemplate.query(QueryConstants.INSERT_TRANSACTION, new BeanPropertyRowMapper<>(WealthTransactionEntity.class), entity.getUserId(),
				entity.getKind(), entity.getCategory(), entity.getDescription(), entity.getAmount(), entity.getAccountId(), entity.getOccurredOn(), entity.getOccurredAt(), entity.getExternalRef(), entity.getReviewStatus());
		if (!rows.isEmpty() && rows.get(0).getAccountId() != null) {
			writeBalance(entity.getUserId(), rows.get(0).getId(), false);
			applyOffers(entity.getUserId(), rows.get(0).getId());
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | inserted=" + rows.size());
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public List<WealthTransactionEntity> findStatementMatches(String userId, String accountId, java.math.BigDecimal amount, String direction, String day) {
		return jdbcTemplate.query(QueryConstants.FIND_STATEMENT_MATCHES, new BeanPropertyRowMapper<>(WealthTransactionEntity.class), userId, accountId, accountId, amount, day, day, direction);
	}

	@Override
	public List<WealthTransactionEntity> findSameSecond(String userId, String accountId, java.math.BigDecimal amount, String direction, java.sql.Timestamp at) {
		return jdbcTemplate.query(QueryConstants.FIND_SAME_SECOND_TRANSACTION, new BeanPropertyRowMapper<>(WealthTransactionEntity.class), userId, accountId, accountId, amount, at, direction);
	}

	@Override
	@Transactional
	public int fillMissing(String userId, WealthTransactionEntity stored, String accountId, java.sql.Timestamp at, String description) {
		setActor(new WealthTransactionEntity());
		int filled = 0;
		if (accountId != null && stored.getAccountId() == null && jdbcTemplate.update(QueryConstants.ASSIGN_TRANSACTION_ACCOUNT_BY_ID, accountId, userId, stored.getId()) > 0) {
			writeBalance(userId, stored.getId(), false);
			applyOffers(userId, stored.getId());
			filled++;
		}
		if (at != null && stored.getOccurredAt() == null && jdbcTemplate.update(QueryConstants.FILL_TRANSACTION_TIME, at, userId, stored.getId()) > 0) {
			filled++;
		}
		if (description != null && !description.isBlank() && (stored.getDescription() == null || stored.getDescription().isBlank())
				&& jdbcTemplate.update(QueryConstants.FILL_TRANSACTION_DESCRIPTION, description, userId, stored.getId()) > 0) {
			filled++;
		}
		return filled;
	}

	@Override
	@Transactional
	public int markSelfTransfers(String userId, int windowMinutes) {
		setActor(new WealthTransactionEntity());
		return jdbcTemplate.update(QueryConstants.MARK_SELF_TRANSFERS, userId, userId, windowMinutes, windowMinutes, userId);
	}

	@Override
	public List<WealthTransactionEntity> findByIds(String userId, List<String> ids) {
		return ids.isEmpty() ? List.of() : jdbcTemplate.query(QueryConstants.FIND_TRANSACTIONS_BY_IDS, new BeanPropertyRowMapper<>(WealthTransactionEntity.class), userId, String.join(",", ids));
	}

	@Override
	public boolean referenceExists(String userId, String reference) {
		Integer count = jdbcTemplate.queryForObject(QueryConstants.COUNT_TRANSACTION_REFERENCE, Integer.class, userId, reference);
		return count != null && count > 0;
	}

	@Override
	public String findLearnedCategory(String userId, String description) {
		List<String> rows = jdbcTemplate.queryForList(QueryConstants.FIND_LEARNED_CATEGORY, String.class, userId, description);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public String findRuleCategory(String userId, String description, String kind) {
		String payee = PayeeKey.of(description);
		if (payee == null || kind == null) {
			return null;
		}
		// The rules of money going out are kept under spending, whichever group the category sits in.
		List<String> rows = jdbcTemplate.queryForList(CategoryQueryConstants.FIND_RULE_CATEGORY, String.class, userId, payee, PayeeKey.ruleKind(kind));
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public int groupByCategory(String userId, List<String> ids) {
		if (ids == null || ids.isEmpty()) {
			return 0;
		}
		setActor(new WealthTransactionEntity());
		String joined = String.join(",", ids);
		return jdbcTemplate.update(CategoryQueryConstants.GROUP_BY_CATEGORY, userId, joined, joined);
	}

	@Override
	public boolean setTimeIfMissing(String userId, String reference, java.sql.Timestamp at) {
		return jdbcTemplate.update(QueryConstants.SET_TRANSACTION_TIME, at, userId, reference) > 0;
	}

	@Override
	public List<String> findReferences(String userId, List<String> references) {
		return references.isEmpty() ? List.of() : jdbcTemplate.queryForList(QueryConstants.FIND_TRANSACTION_REFERENCES, String.class, userId, String.join("\u001f", references));
	}

	@Override
	public List<String> findHelpTextReferences(String userId, int limit) {
		return jdbcTemplate.queryForList(QueryConstants.FIND_HELP_TEXT_REFERENCES, String.class, userId, limit);
	}

	@Override
	public boolean replaceHelpTextName(String userId, String reference, String name) {
		return jdbcTemplate.update(QueryConstants.REPLACE_HELP_TEXT_NAME, name, userId, reference) > 0;
	}

	@Override
	public boolean accountBelongsTo(String userId, String accountId) {
		Integer count = jdbcTemplate.queryForObject(QueryConstants.COUNT_USER_ACCOUNT, Integer.class, userId, accountId);
		return count != null && count > 0;
	}

	@Override
	@Transactional
	public boolean assignAccountIfMissing(String userId, String reference, String accountId) {
		setActor(new WealthTransactionEntity());
		boolean assigned = jdbcTemplate.update(QueryConstants.ASSIGN_TRANSACTION_ACCOUNT, accountId, userId, reference) > 0;
		if (assigned) {
			List<String> ids = jdbcTemplate.queryForList(QueryConstants.FIND_TRANSACTION_ID_BY_REFERENCE, String.class, userId, reference);
			if (!ids.isEmpty()) {
				writeBalance(userId, ids.get(0), false);
			}
		}
		return assigned;
	}

	@Override
	public List<String> findAccountIdsByDigits(String userId, String digits) {
		return jdbcTemplate.queryForList(QueryConstants.FIND_ACCOUNT_IDS_BY_DIGITS, String.class, userId, digits);
	}

	@Override
	@Transactional
	public boolean delete(String userId, String id) {
		String methodName = "delete";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		WealthTransactionEntity who = new WealthTransactionEntity();
		setActor(who);
		jdbcTemplate.update(QueryConstants.DELETE_TRANSACTION_REWARDS, userId, userId, id);
		writeBalance(userId, id, true);
		jdbcTemplate.update(QueryConstants.CANCEL_TRANSACTION_OFFER_USES, userId, id);
		int removed = jdbcTemplate.update(QueryConstants.DELETE_TRANSACTION, id, userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | removed=" + removed);
		return removed == 1;
	}

	@Override
	public List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> summaryBy(PaginationDto page, String dimension) {
		String methodName = "summaryBy";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName + " | " + dimension);
		String query = switch (dimension) {
		case "category" -> QueryConstants.SUMMARY_BY_CATEGORY;
		case "account" -> QueryConstants.SUMMARY_BY_ACCOUNT;
		case "kind" -> QueryConstants.SUMMARY_BY_KIND;
		case "day" -> QueryConstants.SUMMARY_BY_DAY;
		case "categorymonth" -> QueryConstants.SUMMARY_BY_CATEGORY_MONTH;
		case "month" -> QueryConstants.SUMMARY_BY_MONTH;
		default -> QueryConstants.SUMMARY_TOTAL;
		};
		String q = text(page.getSearchText());
		List<com.wealth.common.model.dto.transaction.TransactionSummaryItemDto> rows = jdbcTemplate.query(query,
				new BeanPropertyRowMapper<>(com.wealth.common.model.dto.transaction.TransactionSummaryItemDto.class), page.getUserId(), text(page.getKind()), text(page.getKind()),
				text(page.getAccountId()), text(page.getAccountId()), text(page.getFromDay()), text(page.getFromDay()), text(page.getToDay()), text(page.getToDay()), q, like(q));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	public List<String> findAccountIdsByLastDigits(String userId, String lastDigits, String bank) {
		return jdbcTemplate.queryForList(QueryConstants.FIND_ACCOUNT_IDS_BY_LAST_DIGITS, String.class, userId, lastDigits, bank);
	}

	@Override
	public List<WealthTransactionEntity> findPendingFromGmail(String userId) {
		String methodName = "findPendingFromGmail";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthTransactionEntity> rows = jdbcTemplate.query(QueryConstants.FIND_GMAIL_PENDING_TRANSACTIONS, new BeanPropertyRowMapper<>(WealthTransactionEntity.class), userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	@Transactional
	public boolean setGmailReviewStatus(String userId, String id, String status) {
		String methodName = "setGmailReviewStatus";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(new WealthTransactionEntity());
		if ("dismissed".equals(status) && jdbcTemplate.queryForObject(QueryConstants.COUNT_PENDING_GMAIL_TRANSACTION, Integer.class, userId, id) > 0) {
			writeBalance(userId, id, true);
		}
		int changed = jdbcTemplate.update(QueryConstants.UPDATE_GMAIL_TRANSACTION_REVIEW, status, userId, id);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | changed=" + changed);
		return changed == 1;
	}
}

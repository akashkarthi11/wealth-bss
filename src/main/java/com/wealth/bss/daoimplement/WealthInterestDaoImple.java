package com.wealth.bss.daoimplement;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthInterestDao;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthBankRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestDayEntity;
import com.wealth.bss.common.model.entity.WealthInterestHistoryEntity;
import com.wealth.bss.common.model.entity.WealthInterestLedgerEntity;
import com.wealth.bss.common.model.entity.WealthInterestLinkEntity;
import com.wealth.bss.common.model.entity.WealthInterestMonthEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateAccountEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestSetupEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.InterestQueryConstants;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.open.OpenBankRateDto;
import com.wealth.common.model.dto.open.OpenRateSlabDto;

@Repository
public class WealthInterestDaoImple extends WealthBaseDaoImple implements IfWealthInterestDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthInterestDaoImple.class);

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final TypeReference<List<OpenRateSlabDto>> SLABS = new TypeReference<>() {
	};
	private static final String OWN_RATE_NOTE = "Rate entered by the account owner on the Interest page";
	private static final String OWN_FD_RATE_NOTE = "FD rate entered by the account owner on the Interest page";
	private static final String OWNER_SOURCE = "owner-entered";
	private static final String OWNER_EVIDENCE = "Entered by the account owner";
	private static final String BANK_RATE_NOTE = "Rate taken from the rate the bank publishes (wealth_bank_rates)";

	public WealthInterestDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthInterestLinkEntity> findLinks(String userId, String accountId) {
		LOGGER.info(WealthServiceConstants.ENTERING + "findLinks");
		if (accountId == null) {
			return jdbcTemplate.query(InterestQueryConstants.FIND_LINKS_BY_USER + InterestQueryConstants.FIND_LINKS_ORDER, new BeanPropertyRowMapper<>(WealthInterestLinkEntity.class), userId);
		}
		return jdbcTemplate.query(InterestQueryConstants.FIND_LINKS_BY_USER + InterestQueryConstants.FIND_LINKS_ONE_ACCOUNT + InterestQueryConstants.FIND_LINKS_ORDER,
				new BeanPropertyRowMapper<>(WealthInterestLinkEntity.class), userId, accountId);
	}

	@Override
	public List<WealthInterestLinkEntity> findOverview(String userId, String month) {
		LOGGER.info(WealthServiceConstants.ENTERING + "findOverview");
		return jdbcTemplate.query(InterestQueryConstants.FIND_OVERVIEW_LINKS, new BeanPropertyRowMapper<>(WealthInterestLinkEntity.class), userId, month, userId);
	}

	@Override
	public List<WealthAccountEntity> findUnlinked(String userId) {
		return jdbcTemplate.query(InterestQueryConstants.FIND_UNLINKED_ACCOUNTS, new BeanPropertyRowMapper<>(WealthAccountEntity.class), userId);
	}

	@Override
	public List<WealthInterestRateEntity> findRates(String productId, String productKey) {
		return jdbcTemplate.query(InterestQueryConstants.FIND_RATES, new BeanPropertyRowMapper<>(WealthInterestRateEntity.class), productId, productKey);
	}

	@Override
	public WealthInterestRateEntity findOpenRate(String productKey) {
		List<WealthInterestRateEntity> rows = jdbcTemplate.query(InterestQueryConstants.FIND_OPEN_RATE, new BeanPropertyRowMapper<>(WealthInterestRateEntity.class), productKey);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public WealthInterestLinkEntity findLinkOf(String accountId) {
		List<WealthInterestLinkEntity> rows = jdbcTemplate.query(InterestQueryConstants.FIND_LINK_OF_ACCOUNT, new BeanPropertyRowMapper<>(WealthInterestLinkEntity.class), accountId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public List<WealthAccountBalanceEntity> findBalancesSince(String accountId, Timestamp since) {
		return jdbcTemplate.query(InterestQueryConstants.FIND_BALANCES_SINCE, new BeanPropertyRowMapper<>(WealthAccountBalanceEntity.class), accountId, since);
	}

	@Override
	public List<WealthInterestLedgerEntity> findLedger(String userId, String accountKey, String productKey, String partitionKey) {
		return jdbcTemplate.query(InterestQueryConstants.FIND_LEDGER, new BeanPropertyRowMapper<>(WealthInterestLedgerEntity.class), userId, accountKey, productKey, partitionKey);
	}

	@Override
	public BigDecimal sumLedger(String userId, String accountId, String productKey, String fromDay, String toDay) {
		BigDecimal sum = jdbcTemplate.queryForObject(InterestQueryConstants.SUM_LEDGER_PERIOD, BigDecimal.class, userId, accountId, productKey, fromDay, toDay);
		return sum == null ? BigDecimal.ZERO : sum;
	}

	@Override
	public WealthInterestMonthEntity findMonthStatement(String userId, String productKey, String month) {
		List<WealthInterestMonthEntity> rows = jdbcTemplate.query(InterestQueryConstants.FIND_MONTH_STATEMENT, new BeanPropertyRowMapper<>(WealthInterestMonthEntity.class), userId, productKey, month);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public WealthInterestMonthEntity sumLedgerMonth(String userId, String accountKey, String productKey, String month, String afterDay) {
		List<WealthInterestMonthEntity> rows = jdbcTemplate.query(InterestQueryConstants.SUM_LEDGER_MONTH, new BeanPropertyRowMapper<>(WealthInterestMonthEntity.class), userId, accountKey, productKey,
				month, afterDay, afterDay);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public List<WealthInterestHistoryEntity> findHistory(String userId) {
		return jdbcTemplate.query(InterestQueryConstants.FIND_HISTORY, new BeanPropertyRowMapper<>(WealthInterestHistoryEntity.class), userId);
	}

	@Override
	public List<WealthInterestDayEntity> findDays(String userId, String fromDay) {
		return jdbcTemplate.query(InterestQueryConstants.FIND_DAILY, new BeanPropertyRowMapper<>(WealthInterestDayEntity.class), userId, fromDay);
	}

	@Override
	public List<WealthInterestDayEntity> findDayMoves(String userId, String accountId, String fromDay) {
		return jdbcTemplate.query(InterestQueryConstants.FIND_DAY_MOVES, new BeanPropertyRowMapper<>(WealthInterestDayEntity.class), userId, accountId, fromDay);
	}

	@Override
	public List<WealthInterestDayEntity> findDayTxns(String userId, String accountId, String fromDay) {
		return jdbcTemplate.query(InterestQueryConstants.FIND_DAY_TXNS, new BeanPropertyRowMapper<>(WealthInterestDayEntity.class), userId, accountId, fromDay);
	}

	@Override
	public List<String> findUserIdsWithLinks() {
		return jdbcTemplate.queryForList(InterestQueryConstants.FIND_USERS_WITH_LINKS, String.class);
	}

	@Override
	public boolean isPayoutAccount(String userId, String accountId) {
		return !jdbcTemplate.queryForList(InterestQueryConstants.FIND_PAYOUT_ACCOUNT, String.class, accountId, userId).isEmpty();
	}

	@Override
	@Transactional
	public int insertLedger(String actor, String userId, List<WealthInterestLedgerEntity> rows) {
		LOGGER.info(WealthServiceConstants.ENTERING + "insertLedger | rows=" + rows.size());
		setActor(actor);
		int written = 0;
		for (WealthInterestLedgerEntity r : rows) {
			written += jdbcTemplate.update(InterestQueryConstants.INSERT_LEDGER, userId, r.getProvider(), r.getProductKey(), r.getAccountKey(), r.getPartitionKey(), r.getAccrualDate(), r.getPrincipal(),
					r.getAnnualRate(), r.getDayCount(), r.getInterestAmount(), r.getEntryType(), r.getRevision(), r.getSupersedesId(), r.getSourceRateId(), r.getSourceUrl(), r.getCalculationStatus(),
					r.getNotes(), r.getAccountId(), r.getProductId());
		}
		return written;
	}

	@Override
	@Transactional
	public int saveEntries(String actor, String userId, List<WealthInterestHistoryEntity> entries, String mode) {
		LOGGER.info(WealthServiceConstants.ENTERING + "saveEntries | entries=" + entries.size() + " mode=" + mode);
		setActor(actor);
		String sql = WealthServiceConstants.INTEREST_ENTRY_MONTH.equals(mode) ? InterestQueryConstants.INSERT_ENTRY_UPDATE_MONTH
				: WealthServiceConstants.INTEREST_ENTRY_AMOUNT.equals(mode) ? InterestQueryConstants.INSERT_ENTRY_UPDATE_AMOUNT : InterestQueryConstants.INSERT_ENTRY_ONCE;
		int changed = 0;
		for (WealthInterestHistoryEntity e : entries) {
			changed += jdbcTemplate.queryForList(sql, String.class, userId, e.getDescription(), e.getAmount(), e.getAccountId(), e.getOccurredOn(), e.getExternalRef(), e.getAmount(), e.getAccountId(), userId)
					.size();
		}
		return changed;
	}

	@Override
	@Transactional
	public void settleRecordMode(String actor, String userId, String productKey, String accountKey, List<String> months, boolean day) {
		setActor(actor);
		for (String month : months) {
			String monthRef = WealthServiceConstants.INTEREST_REF_MONTH + productKey + ":" + month;
			String dayLike = WealthServiceConstants.INTEREST_REF_DAY + productKey + ":" + accountKey + ":" + month + "-%";
			if (day) {
				jdbcTemplate.queryForList(InterestQueryConstants.MARK_MONTH_ENTRY_DUPLICATE, String.class, userId, dayLike, userId, monthRef);
				jdbcTemplate.queryForList(InterestQueryConstants.UNMARK_DAY_ENTRIES, String.class, userId, dayLike, userId, monthRef);
			} else {
				jdbcTemplate.queryForList(InterestQueryConstants.MARK_DAY_ENTRIES_DUPLICATE, String.class, userId, monthRef, userId, dayLike);
				jdbcTemplate.queryForList(InterestQueryConstants.UNMARK_MONTH_ENTRY, String.class, userId, monthRef, userId, dayLike);
			}
		}
	}

	@Override
	@Transactional
	public boolean createSource(WealthInterestSetupEntity s) {
		LOGGER.info(WealthServiceConstants.ENTERING + "createSource");
		setActor(s);
		saveDeposit(s);
		List<String> product = jdbcTemplate.queryForList(InterestQueryConstants.INSERT_PRODUCT, String.class, s.getProductKey(), s.getBankName(), s.getUserId(), s.getCreditFrequency(), s.getUserId());
		if (product.isEmpty()) {
			return false;
		}
		String note = s.getFdPayout() != null ? OWN_FD_RATE_NOTE : OWN_RATE_NOTE;
		jdbcTemplate.queryForList(InterestQueryConstants.INSERT_FIRST_RATE, String.class, s.getBankName(), s.getProductKey(), s.getAnnualRate(), s.getRateFrom(), source(s), s.getActor(), note(s, note), evidence(s),
				s.getProductKey(),
				s.getUserId(), s.getProductKey());
		jdbcTemplate.queryForList(InterestQueryConstants.INSERT_LINK, String.class, s.getAccountId(), s.getCreditFrequency(), s.getCreditAnchor(), s.getBalanceMaxAgeDays(), s.isPaused(), s.getRecordMode(),
				s.getPayoutAccountId(), s.getProductKey(), s.getUserId());
		return true;
	}

	@Override
	@Transactional
	public void updateSource(WealthInterestSetupEntity s) {
		LOGGER.info(WealthServiceConstants.ENTERING + "updateSource");
		setActor(s);
		saveDeposit(s);
		jdbcTemplate.queryForList(InterestQueryConstants.UPDATE_LINK, String.class, s.getCreditFrequency(), s.getCreditAnchor(), s.getBalanceMaxAgeDays(), s.isPaused(), s.getRecordMode(),
				s.getPayoutAccountId(), s.getAccountId(), s.getProductId());
		if (s.isOwnProduct()) {
			jdbcTemplate.queryForList(InterestQueryConstants.UPDATE_PRODUCT_FREQUENCY, String.class, s.getCreditFrequency(), s.getProductId(), s.getUserId());
		}
		if (s.getAnnualRate() != null) {
			String note = s.getFdPayout() != null ? OWN_FD_RATE_NOTE : OWN_RATE_NOTE;
			jdbcTemplate.queryForList(InterestQueryConstants.INSERT_RATE_CHANGE, String.class, s.getBankName(), s.getProductKey(), s.getProductId(), s.getAnnualRate(), s.getRateFrom(), source(s), s.getActor(),
					note(s, note), evidence(s));
			if (s.getOpenRateId() != null) {
				jdbcTemplate.queryForList(InterestQueryConstants.CLOSE_RATE, String.class, s.getRateFrom(), s.getCloseNote(), s.getOpenRateId());
			}
		}
	}

	private void saveDeposit(WealthInterestSetupEntity s) {
		if (s.getFdPayout() != null) {
			jdbcTemplate.queryForList(InterestQueryConstants.UPDATE_ACCOUNT_DEPOSIT, String.class, s.getFdPrincipal(), s.getFdBookedOn(), s.getFdMaturityOn(), s.getFdPayout(), s.getFdCompounding(),
					s.getAccountId(), s.getUserId());
		}
	}

	// A rate the owner typed has the fixed source and evidence; one taken from the bank's published rate carries the page and the words read there.
	private static String source(WealthInterestSetupEntity s) {
		return s.getRateSource() == null || s.getRateSource().isBlank() ? OWNER_SOURCE : s.getRateSource();
	}

	private static String evidence(WealthInterestSetupEntity s) {
		return s.getRateSource() == null || s.getRateSource().isBlank() ? OWNER_EVIDENCE : s.getRateEvidence() == null ? "" : s.getRateEvidence();
	}

	private static String note(WealthInterestSetupEntity s, String ownNote) {
		return s.getRateSource() == null || s.getRateSource().isBlank() ? ownNote : BANK_RATE_NOTE;
	}

	@Override
	@Transactional
	public void changeRate(WealthInterestSetupEntity s) {
		LOGGER.info(WealthServiceConstants.ENTERING + "changeRate");
		setActor(s);
		jdbcTemplate.queryForList(InterestQueryConstants.INSERT_RATE_CHANGE, String.class, s.getBankName(), s.getProductKey(), s.getProductId(), s.getAnnualRate(), s.getRateFrom(), source(s), s.getActor(),
				note(s, OWN_RATE_NOTE), evidence(s));
		if (s.getOpenRateId() != null) {
			jdbcTemplate.queryForList(InterestQueryConstants.CLOSE_RATE, String.class, s.getRateFrom(), s.getCloseNote(), s.getOpenRateId());
		}
	}

	@Override
	public List<WealthBankRateEntity> findOpenBankRates() {
		return jdbcTemplate.query(InterestQueryConstants.FIND_OPEN_BANK_RATES, new BeanPropertyRowMapper<>(WealthBankRateEntity.class));
	}

	@Override
	@Transactional
	public void saveBankRate(String openId, WealthBankRateEntity rate) {
		LOGGER.info(WealthServiceConstants.ENTERING + "saveBankRate");
		setActor(WealthServiceConstants.ACTOR_CRON);
		if (openId != null) {
			jdbcTemplate.update(InterestQueryConstants.CLOSE_BANK_RATE, rate.getEffectiveFrom(), openId);
		}
		jdbcTemplate.update(InterestQueryConstants.INSERT_BANK_RATE, rate.getBankName(), rate.getAnnualRate(), rate.getCreditFrequency(), rate.getEffectiveFrom(), rate.getSourceUrl(), rate.getEvidence());
	}

	@Override
	public void touchBankRate(String id) {
		jdbcTemplate.update(InterestQueryConstants.TOUCH_BANK_RATE, id);
	}

	@Override
	public List<OpenBankRateDto> findOpenPageRates() {
		return jdbcTemplate.query(InterestQueryConstants.FIND_OPEN_PAGE_RATES, (rs, row) -> {
			OpenBankRateDto dto = new OpenBankRateDto();
			dto.setBank(rs.getString("BANK_NAME"));
			dto.setUrl(rs.getString("SOURCE_URL"));
			dto.setPaid(rs.getString("CREDIT_FREQUENCY"));
			dto.setCheckedOn(rs.getString("CHECKED_ON"));
			dto.setSlabs(slabs(rs.getString("SLABS")));
			return dto;
		});
	}

	private static List<OpenRateSlabDto> slabs(String json) {
		try {
			return JSON.readValue(json, SLABS);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("A stored rate could not be read");
		}
	}

	@Override
	public List<RatePage> findPublicRatePages() {
		return jdbcTemplate.query(InterestQueryConstants.FIND_PUBLIC_RATE_PAGES, (rs, row) -> new RatePage(rs.getString("BANK_NAME"), rs.getString("SOURCE_URL"), List.of(rs.getString("PAGE_WORDS").split("[|]"))));
	}

	@Override
	public void markPublicRate(String bank, boolean stated) {
		jdbcTemplate.update(stated ? InterestQueryConstants.CONFIRM_PUBLIC_RATE : InterestQueryConstants.HIDE_PUBLIC_RATE, bank);
	}

	@Override
	public List<WealthInterestRateAccountEntity> findSavingsForRates() {
		return jdbcTemplate.query(InterestQueryConstants.FIND_SAVINGS_FOR_RATES, new BeanPropertyRowMapper<>(WealthInterestRateAccountEntity.class));
	}
}

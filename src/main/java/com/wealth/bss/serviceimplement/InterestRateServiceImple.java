package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthInterestDao;
import com.wealth.bss.common.model.dao.IfWealthInterestDao.RatePage;
import com.wealth.bss.common.model.entity.WealthBankRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateAccountEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestSetupEntity;
import com.wealth.bss.config.BankRateClient;
import com.wealth.bss.config.BankRateClient.Published;
import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfInterestRateService;
import com.wealth.common.logger.KarthiLogger;

@Service
public class InterestRateServiceImple implements IfInterestRateService {

	private static final KarthiLogger LOGGER = new KarthiLogger(InterestRateServiceImple.class);
	private static final BigDecimal SAME_RATE = new BigDecimal("0.000001");
	static final String FROM_BANK_PAGE = "bank_page";

	private final IfWealthInterestDao dao;
	private final BankRateClient pages;
	private final IfNexusReadService nexusRead;
	private final Clock clock;

	@Autowired
	public InterestRateServiceImple(IfWealthInterestDao dao, BankRateClient pages, IfNexusReadService nexusRead) {
		this(dao, pages, nexusRead, Clock.system(InterestEngine.IST));
	}

	InterestRateServiceImple(IfWealthInterestDao dao, BankRateClient pages, IfNexusReadService nexusRead, Clock clock) {
		this.dao = dao;
		this.pages = pages;
		this.nexusRead = nexusRead;
		this.clock = clock;
	}

	@Override
	public String refresh() {
		LocalDate today = InterestEngine.istDay(clock.instant());
		List<String> unread = new ArrayList<>();
		int read = 0;
		int changed = 0;
		Map<String, List<WealthBankRateEntity>> open = openByBank();
		for (String bank : pages.banks()) {
			try {
				Published page = pages.read(bank);
				read++;
				changed += store(page, first(open.get(key(bank))), today) ? 1 : 0;
			} catch (RuntimeException e) {
				// The stored rate stays as it is; the page is read again the next night.
				unread.add(bank);
				LOGGER.warn("A bank's rate page could not be used (" + bank + "): " + (e instanceof IllegalStateException ? e.getMessage() : e.getClass().getSimpleName()));
			}
		}
		if (changed > 0) {
			open = openByBank();
		}
		int setUp = 0;
		int moved = 0;
		for (WealthInterestRateAccountEntity account : dao.findSavingsForRates()) {
			WealthBankRateEntity rate = slab(open.get(key(account.getBankName())), account.getBalance());
			if (rate == null) {
				continue;
			}
			try {
				if (!account.isLinked()) {
					setUp += setUp(account, rate, today) ? 1 : 0;
				} else if (account.isOwnProduct() && FROM_BANK_PAGE.equals(rate.getSourceKind())) {
					moved += follow(account, rate, today) ? 1 : 0;
				}
			} catch (RuntimeException e) {
				LOGGER.warn("An account could not be given its bank's rate (" + e.getClass().getSimpleName() + ")");
			}
		}
		String note = "Bank rates: " + read + (read == 1 ? " page read" : " pages read") + (unread.isEmpty() ? "" : " (not " + String.join(", ", unread) + ")") + ", " + changed + " changed, " + setUp
				+ (setUp == 1 ? " account set up, " : " accounts set up, ") + moved + (moved == 1 ? " account rate updated." : " account rates updated.") + checkPublic();
		LOGGER.info(note);
		return note;
	}

	// The banks kept only for the public rates page. No account is ever given one of these rates. Never fails the job.
	private String checkPublic() {
		int checked = 0;
		List<String> gone = new ArrayList<>();
		List<String> unread = new ArrayList<>();
		try {
			for (RatePage page : dao.findPublicRatePages()) {
				try {
					boolean stated = pages.states(page.bank(), page.url(), page.words());
					dao.markPublicRate(page.bank(), stated);
					checked += stated ? 1 : 0;
					if (!stated) {
						gone.add(page.bank());
					}
				} catch (RuntimeException e) {
					unread.add(page.bank());
				}
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The public rates could not be checked (" + e.getClass().getSimpleName() + ")");
			return "";
		}
		return checked + gone.size() + unread.size() == 0 ? "" : " Public page: " + checked + " confirmed" + (gone.isEmpty() ? "" : ", rate changed and hidden: " + String.join(", ", gone))
				+ (unread.isEmpty() ? "" : ", not read: " + String.join(", ", unread)) + ".";
	}

	// What the page says against what is stored: nothing stored is a first period from today; the same rate only moves the time it was checked; another rate ends the stored period
	// the day before and starts a new one from today. A period that itself starts today is left for the next night. True when a period was written.
	private boolean store(Published page, WealthBankRateEntity stored, LocalDate today) {
		if (stored != null && stored.getAnnualRate().subtract(page.annualRate()).abs().compareTo(SAME_RATE) <= 0) {
			dao.touchBankRate(stored.getId());
			return false;
		}
		if (stored != null && !LocalDate.parse(stored.getEffectiveFrom()).isBefore(today)) {
			return false;
		}
		WealthBankRateEntity next = new WealthBankRateEntity();
		next.setBankName(page.bank());
		next.setAnnualRate(page.annualRate());
		next.setCreditFrequency(page.creditFrequency());
		next.setEffectiveFrom(today.toString());
		next.setSourceUrl(page.url());
		next.setEvidence(page.evidence());
		dao.saveBankRate(stored == null ? null : stored.getId(), next);
		LOGGER.info("Bank rate stored for " + page.bank() + ": " + page.annualRate().movePointRight(2).stripTrailingZeros().toPlainString() + "% from " + today);
		return true;
	}

	// A savings account with no interest set-up gets one, as the Interest screen would make it: its own product, its bank's rate and how often that bank pays. The rate covers the
	// last 90 days too, so the balances already recorded earn at once, but never from before the day the bank's rate applies.
	private boolean setUp(WealthInterestRateAccountEntity account, WealthBankRateEntity rate, LocalDate today) {
		LocalDate applies = LocalDate.parse(rate.getEffectiveFrom());
		LocalDate back = today.minusDays(InterestEngine.MAX_CATCH_UP_DAYS);
		WealthInterestSetupEntity setup = new WealthInterestSetupEntity();
		setup.setActor(WealthServiceConstants.ACTOR_CRON);
		setup.setUserId(account.getUserId());
		setup.setAccountId(account.getAccountId());
		setup.setBankName(account.getBankName());
		setup.setPaused(false);
		setup.setCreditFrequency(rate.getCreditFrequency());
		Integer months = InterestEngine.FREQ_MONTHS.get(rate.getCreditFrequency());
		setup.setCreditAnchor(months == null ? null : periodStart(today, months).toString());
		setup.setRecordMode(WealthServiceConstants.INTEREST_RECORD_DAY);
		setup.setBalanceMaxAgeDays(WealthServiceConstants.INTEREST_OWN_MAX_AGE_DAYS);
		setup.setProductKey(WealthServiceConstants.INTEREST_PRODUCT_PREFIX + account.getAccountId());
		setup.setAnnualRate(rate.getAnnualRate());
		setup.setRateFrom((applies.isAfter(back) ? applies : back).toString());
		setup.setRateSource(rate.getSourceUrl());
		setup.setRateEvidence(rate.getEvidence());
		if (!dao.createSource(setup)) {
			return false;
		}
		evict(account.getUserId());
		LOGGER.info("Interest set up for a " + account.getBankName() + " savings account at its bank's rate");
		return true;
	}

	// An account already set up moves to the rate read from its bank's page: a new period from today, the open one closed the day before. A period that itself starts today (the owner
	// has just set it, or last night's change) is left alone.
	private boolean follow(WealthInterestRateAccountEntity account, WealthBankRateEntity rate, LocalDate today) {
		WealthInterestRateEntity current = dao.findOpenRate(account.getProductKey());
		if (current == null || current.getAnnualRate().subtract(rate.getAnnualRate()).abs().compareTo(SAME_RATE) <= 0 || !LocalDate.parse(current.getEffectiveFrom()).isBefore(today)) {
			return false;
		}
		String percent = rate.getAnnualRate().movePointRight(2).stripTrailingZeros().toPlainString();
		WealthInterestSetupEntity setup = new WealthInterestSetupEntity();
		setup.setActor(WealthServiceConstants.ACTOR_CRON);
		setup.setUserId(account.getUserId());
		setup.setAccountId(account.getAccountId());
		setup.setBankName(account.getBankName());
		setup.setProductKey(account.getProductKey());
		setup.setProductId(account.getProductId());
		setup.setAnnualRate(rate.getAnnualRate());
		setup.setRateFrom(today.toString());
		setup.setOpenRateId(current.getId());
		setup.setCloseNote(" [closed: the bank's page showed " + percent + "% on " + today + "]");
		setup.setRateSource(rate.getSourceUrl());
		setup.setRateEvidence(rate.getEvidence());
		dao.changeRate(setup);
		evict(account.getUserId());
		LOGGER.info("An account's rate moved to its bank's published " + percent + "% from " + today);
		return true;
	}

	private void evict(String userId) {
		nexusRead.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId);
		nexusRead.evict(WealthServiceConstants.NEXUS_READ_INTEREST, userId);
	}

	private Map<String, List<WealthBankRateEntity>> openByBank() {
		Map<String, List<WealthBankRateEntity>> byBank = new HashMap<>();
		for (WealthBankRateEntity row : dao.findOpenBankRates()) {
			byBank.computeIfAbsent(key(row.getBankName()), k -> new ArrayList<>()).add(row);
		}
		return byBank;
	}

	private static String key(String bank) {
		return bank == null ? "" : bank.trim().toLowerCase(Locale.ROOT);
	}

	private static WealthBankRateEntity first(List<WealthBankRateEntity> rows) {
		return rows == null || rows.isEmpty() ? null : rows.get(0);
	}

	// The slab that holds the balance (an account with no balance yet counts as empty); null when the bank has no rate for that balance.
	static WealthBankRateEntity slab(List<WealthBankRateEntity> rows, BigDecimal balance) {
		if (rows == null) {
			return null;
		}
		BigDecimal held = balance == null || balance.signum() < 0 ? BigDecimal.ZERO : balance;
		for (WealthBankRateEntity row : rows) {
			BigDecimal from = row.getBalanceFrom() == null ? BigDecimal.ZERO : row.getBalanceFrom();
			if (held.compareTo(from) >= 0 && (row.getBalanceTo() == null || held.compareTo(row.getBalanceTo()) <= 0)) {
				return row;
			}
		}
		return null;
	}

	// The first day of the bank's current period, counted from January: a quarterly payer's periods end with March, June, September and December.
	static LocalDate periodStart(LocalDate today, int months) {
		int index = (today.getMonthValue() - 1) / months * months;
		return LocalDate.of(today.getYear(), index + 1, 1);
	}
}

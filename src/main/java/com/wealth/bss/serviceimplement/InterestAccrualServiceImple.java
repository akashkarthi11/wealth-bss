package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthInterestDao;
import com.wealth.bss.common.model.entity.WealthInterestHistoryEntity;
import com.wealth.bss.common.model.entity.WealthInterestLedgerEntity;
import com.wealth.bss.common.model.entity.WealthInterestLinkEntity;
import com.wealth.bss.common.model.entity.WealthInterestMonthEntity;
import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.config.InterestEngine.Balance;
import com.wealth.bss.config.InterestEngine.Credit;
import com.wealth.bss.config.InterestEngine.Entry;
import com.wealth.bss.config.InterestEngine.Input;
import com.wealth.bss.config.InterestEngine.Plan;
import com.wealth.bss.config.InterestEngine.Rate;
import com.wealth.bss.config.InterestEngine.Row;
import com.wealth.bss.config.InterestEngine.Terms;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfInterestAccrualService;
import com.wealth.common.logger.KarthiLogger;

@Service
public class InterestAccrualServiceImple implements IfInterestAccrualService {

	private static final KarthiLogger LOGGER = new KarthiLogger(InterestAccrualServiceImple.class);

	private static final String DOT = " · ";
	private static final int DESCRIPTION_MAX = 180;
	private static final Map<String, String> FREQUENCY_LABEL = Map.of("monthly", "monthly", "bimonthly", "2-monthly", "quarterly", "quarterly", "half_yearly", "half-yearly", "yearly", "yearly");
	private static final Map<String, String> PAYOUT_LABEL = Map.of("monthly", "monthly", "quarterly", "quarterly", "yearly", "yearly", "cumulative", "at maturity");

	private final IfWealthInterestDao interestDao;
	private final Clock clock;

	@Autowired
	public InterestAccrualServiceImple(IfWealthInterestDao interestDao) {
		this(interestDao, Clock.system(InterestEngine.IST));
	}

	InterestAccrualServiceImple(IfWealthInterestDao interestDao, Clock clock) {
		this.interestDao = interestDao;
		this.clock = clock;
	}

	@Override
	public List<Outcome> accrue(String userId) {
		LOGGER.info(WealthServiceConstants.ENTERING + "accrue");
		return run(userId, null, true);
	}

	@Override
	public Outcome preview(String userId, String accountId) {
		List<Outcome> outcomes = run(userId, accountId, false);
		return outcomes.isEmpty() ? null : outcomes.get(0);
	}

	@Override
	public List<String> userIds() {
		return interestDao.findUserIdsWithLinks();
	}

	private List<Outcome> run(String userId, String accountId, boolean write) {
		LocalDate through = InterestEngine.istDay(clock.instant()).minusDays(1);
		List<Outcome> out = new ArrayList<>();
		for (WealthInterestLinkEntity link : interestDao.findLinks(userId, accountId)) {
			if (Boolean.TRUE.equals(link.getPaused())) {
				out.add(new Outcome(link.getAccountId(), "paused", 0, 0, 0, BigDecimal.ZERO));
				continue;
			}
			try {
				out.add(one(userId, link, through, write));
			} catch (RuntimeException e) {
				LOGGER.warn("Interest accrual failed for one account (" + e.getClass().getSimpleName() + ")");
				out.add(new Outcome(link.getAccountId(), "failed", 0, 0, 0, BigDecimal.ZERO));
			}
		}
		return out;
	}

	private Outcome one(String userId, WealthInterestLinkEntity l, LocalDate through, boolean write) {
		String kind = InterestEngine.accountKind(l.getSubtypeCode(), l.getProductKey(), l.getAccountName());
		boolean fd = InterestEngine.KIND_FD.equals(kind);
		List<Rate> rates = interestDao.findRates(l.getProductId(), l.getProductKey()).stream()
				.map(r -> new Rate(r.getId(), r.getAnnualRate(), LocalDate.parse(r.getEffectiveFrom()), date(r.getEffectiveTo()), r.getSourceUrl())).toList();
		LocalDate booked = fd ? date(l.getFdBookedOn()) : null;
		// A deposit looks back to its booking date (its latest balance may be old); any other account to the catch-up window.
		Timestamp since = booked != null ? Timestamp.from(booked.minusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant()) : Timestamp.from(clock.instant().minus(InterestEngine.MAX_CATCH_UP_DAYS + 5L, ChronoUnit.DAYS));
		List<Balance> balances = interestDao.findBalancesSince(l.getAccountId(), since).stream()
				.map(b -> new Balance(b.getAsOf().toInstant(), b.getBalance(), b.getStatus(), b.getEnteredBy())).toList();
		List<Entry> ledger = interestDao.findLedger(userId, l.getAccountKey(), l.getProductKey(), l.getPartitionKey()).stream()
				.map(e -> new Entry(e.getId(), LocalDate.parse(e.getAccrualDate()), e.getRevision(), e.getInterestAmount(), e.getCalculationStatus())).toList();
		Terms terms = fd ? new Terms(l.getFdPrincipal(), date(l.getFdBookedOn()), date(l.getFdMaturityOn()), l.getFdPayout(), l.getFdCompounding()) : null;
		boolean dailyCredit = !fd && WealthServiceConstants.INTEREST_FREQ_DAILY.equals(l.getCreditFrequency());
		Integer months = fd ? null : InterestEngine.FREQ_MONTHS.get(l.getCreditFrequency());
		Credit credit = months == null ? null : new Credit(months, l.getCreditAnchor() == null ? InterestEngine.DEFAULT_ANCHOR : LocalDate.parse(l.getCreditAnchor()), null);
		// A deposit set up on the Interest page is paid out every N months from its booking date (the last period ends the day before maturity), or all at maturity.
		boolean fdPaid = fd && l.getLinkFrequency() != null && terms.bookedOn() != null;
		Credit fdCredit = fdPaid && !InterestEngine.PAYOUT_CUMULATIVE.equals(terms.payout()) && InterestEngine.FREQ_MONTHS.containsKey(terms.payout())
				? new Credit(InterestEngine.FREQ_MONTHS.get(terms.payout()), terms.bookedOn(), terms.maturityOn() == null ? null : terms.maturityOn().minusDays(1)) : null;
		int maxAge = l.getBalanceMaxAgeDays() != null && l.getBalanceMaxAgeDays() > 0 ? l.getBalanceMaxAgeDays() : InterestEngine.STALE_PRINCIPAL_DAYS;
		// A bank account is worked out on its balance as it stands: the saved one plus the transactions since (interest entries are left out, the engine adds the interest itself).
		TreeMap<LocalDate, BigDecimal> moves = new TreeMap<>();
		List<InterestEngine.Late> late = new ArrayList<>();
		if (!fd) {
			interestDao.findDayMoves(userId, l.getAccountId(), through.minusDays(InterestEngine.MAX_CATCH_UP_DAYS + 5L).toString()).forEach(m -> moves.put(LocalDate.parse(m.getDay()), m.getAmount()));
			interestDao.findDayTxns(userId, l.getAccountId(), through.minusDays(InterestEngine.MAX_CATCH_UP_DAYS + 5L).toString()).forEach(m -> late.add(new InterestEngine.Late(LocalDate.parse(m.getDay()), Instant.parse(m.getCreatedAt()), m.getAmount())));
		}
		Plan plan = InterestEngine.plan(new Input(kind, balances, rates, terms, ledger, through, dailyCredit, credit != null ? credit : fdCredit, maxAge, moves, late));
		long belowZero = plan.skipped().stream().filter(s -> InterestEngine.BELOW_ZERO.equals(s.reason())).count();
		if (belowZero > 0) {
			LOGGER.warn("Interest: " + belowZero + " day(s) skipped for one account because its balance works out below zero (a transaction is missing or wrongly recorded)");
		}
		BigDecimal total = plan.rows().stream().map(Row::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
		int written = 0;
		if (write) {
			if (!plan.rows().isEmpty()) {
				written = interestDao.insertLedger(WealthServiceConstants.ACTOR_CRON, userId, plan.rows().stream().map(r -> ledgerRow(l, r)).toList());
			}
			entries(userId, l, plan, through, dailyCredit, credit != null, fdPaid, fdCredit != null, terms);
		}
		return new Outcome(l.getAccountId(), plan.status(), plan.rows().size(), written, plan.corrections(), InterestEngine.round8(total));
	}

	// The income entries that follow from the ledger. Each kind is on its own: one that fails is logged and the others still run.
	private void entries(String userId, WealthInterestLinkEntity l, Plan plan, LocalDate through, boolean dailyCredit, boolean periodic, boolean fdPaid, boolean fdPeriodic, Terms terms) {
		if (dailyCredit) {
			boolean byDay = !WealthServiceConstants.INTEREST_RECORD_MONTH.equals(l.getRecordMode());
			attempt(() -> {
				if (byDay) {
					dayEntries(userId, l, plan.dayTotals(), through);
				} else {
					// last month too: its entry moves to the day after its last interest day, so a late month still counts
					monthEntry(userId, l, through.withDayOfMonth(1).minusDays(1));
					monthEntry(userId, l, through);
				}
			});
			String thisMonth = through.toString().substring(0, 7);
			String lastMonth = through.withDayOfMonth(1).minusMonths(1).toString().substring(0, 7);
			attempt(() -> interestDao.settleRecordMode(WealthServiceConstants.ACTOR_CRON, userId, l.getProductKey(), l.getAccountKey(), List.of(lastMonth, thisMonth), byDay));
		}
		if (periodic) {
			attempt(() -> periodEntries(userId, l, plan.creditTotals(), through));
		}
		if (fdPaid && !plan.dayTotals().isEmpty()) {
			// A cumulative deposit pays everything it earned on the day it matures (the interest runs to the day before).
			Map<LocalDate, BigDecimal> totals = fdPeriodic ? plan.creditTotals() : maturityTotal(terms, plan, through);
			if (totals != null) {
				attempt(() -> fdEntries(userId, l, terms, totals, through));
			}
		}
	}

	private static Map<LocalDate, BigDecimal> maturityTotal(Terms terms, Plan plan, LocalDate through) {
		if (!InterestEngine.PAYOUT_CUMULATIVE.equals(terms.payout()) || terms.maturityOn() == null || terms.maturityOn().minusDays(1).isAfter(through)) {
			return null;
		}
		BigDecimal sum = plan.dayTotals().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
		return Map.of(terms.maturityOn(), InterestEngine.round2(sum));
	}

	private static void attempt(Runnable step) {
		try {
			step.run();
		} catch (RuntimeException e) {
			LOGGER.warn("An interest entry step failed (" + e.getClass().getSimpleName() + ")");
		}
	}

	// One income entry per account and month, at the app's month-to-date figure (the latest statement of the month, then the nightly days after it), updated as days are added.
	private void monthEntry(String userId, WealthInterestLinkEntity l, LocalDate through) {
		String month = through.toString().substring(0, 7);
		WealthInterestMonthEntity statement = interestDao.findMonthStatement(userId, l.getProductKey(), month);
		WealthInterestMonthEntity ledger = interestDao.sumLedgerMonth(userId, l.getAccountKey(), l.getProductKey(), month, statement == null ? null : statement.getPeriodEnd());
		BigDecimal amount = InterestEngine.round2((statement == null || statement.getTotal() == null ? BigDecimal.ZERO : statement.getTotal())
				.add(ledger == null || ledger.getAmount() == null ? BigDecimal.ZERO : ledger.getAmount()));
		if (amount.signum() <= 0) {
			return;
		}
		String day = ledger != null && ledger.getLastDay() != null ? ledger.getLastDay() : statement == null ? null : statement.getPeriodEnd();
		if (day == null) {
			return;
		}
		// the bank credits a day's interest the day after, so it moves the balance shown from then on (rules 13)
		day = LocalDate.parse(day).plusDays(1).toString();
		String label = Month.of(through.getMonthValue()).getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + through.getYear();
		String text = l.getAccountName() + " interest" + DOT + label + " to date (app: " + (statement == null ? "" : "statement to " + statement.getPeriodEnd().substring(8) + " + ") + "nightly accrual)";
		interestDao.saveEntries(WealthServiceConstants.ACTOR_CRON, userId,
				List.of(entry(l.getAccountId(), amount, day, text, WealthServiceConstants.INTEREST_REF_MONTH + l.getProductKey() + ":" + month)), WealthServiceConstants.INTEREST_ENTRY_MONTH);
	}

	// One entry for each day of this month and last month; a late correction of a recent day updates that day's entry.
	private void dayEntries(String userId, WealthInterestLinkEntity l, TreeMap<LocalDate, BigDecimal> dayTotals, LocalDate through) {
		LocalDate from = through.withDayOfMonth(1).minusMonths(1);
		List<WealthInterestHistoryEntity> entries = new ArrayList<>();
		for (Map.Entry<LocalDate, BigDecimal> e : dayTotals.subMap(from, true, through, true).entrySet()) {
			BigDecimal amount = InterestEngine.round2(e.getValue());
			if (amount.signum() > 0) {
				entries.add(entry(l.getAccountId(), amount, e.getKey().plusDays(1).toString(), l.getAccountName() + " interest" + DOT + e.getKey() + " (app: nightly accrual)",
						WealthServiceConstants.INTEREST_REF_DAY + l.getProductKey() + ":" + l.getAccountKey() + ":" + e.getKey()));
			}
		}
		if (!entries.isEmpty()) {
			interestDao.saveEntries(WealthServiceConstants.ACTOR_CRON, userId, entries, WealthServiceConstants.INTEREST_ENTRY_AMOUNT);
		}
	}

	// Interest paid at the end of a period: one entry per account and period, on the day it is paid. A later correction updates the amount while the period ended less than 30 days ago.
	private void periodEntries(String userId, WealthInterestLinkEntity l, Map<LocalDate, BigDecimal> creditTotals, LocalDate through) {
		String label = FREQUENCY_LABEL.getOrDefault(l.getCreditFrequency(), "period");
		List<WealthInterestHistoryEntity> recent = new ArrayList<>();
		List<WealthInterestHistoryEntity> old = new ArrayList<>();
		for (Map.Entry<LocalDate, BigDecimal> e : creditTotals.entrySet()) {
			if (e.getKey().isAfter(through) || e.getValue().signum() <= 0) {
				continue;
			}
			WealthInterestHistoryEntity row = entry(l.getAccountId(), e.getValue(), e.getKey().toString(),
					l.getAccountName() + " interest paid" + DOT + label + " period to " + e.getKey() + " (app: nightly accrual)",
					WealthServiceConstants.INTEREST_REF_CREDIT + l.getProductKey() + ":" + l.getAccountKey() + ":" + e.getKey());
			(!e.getKey().isBefore(through.minusDays(InterestEngine.CORRECTION_WINDOW_DAYS)) ? recent : old).add(row);
		}
		if (!recent.isEmpty()) {
			interestDao.saveEntries(WealthServiceConstants.ACTOR_CRON, userId, recent, WealthServiceConstants.INTEREST_ENTRY_AMOUNT);
		}
		if (!old.isEmpty()) {
			interestDao.saveEntries(WealthServiceConstants.ACTOR_CRON, userId, old, WealthServiceConstants.INTEREST_ENTRY_ONCE);
		}
	}

	// A deposit's interest when it is paid: into the chosen savings or current account for a monthly, quarterly or yearly payout, or on the deposit itself at maturity. Only payments of the last 30 days
	// are written, so setting up an old deposit never back-fills years of entries. The balance shown moves by itself (rules 13); no balance row is written.
	private void fdEntries(String userId, WealthInterestLinkEntity l, Terms terms, Map<LocalDate, BigDecimal> totals, LocalDate through) {
		boolean cumulative = InterestEngine.PAYOUT_CUMULATIVE.equals(terms.payout());
		String toId = !cumulative && l.getPayoutAccountId() != null ? l.getPayoutAccountId() : l.getAccountId();
		boolean elsewhere = !toId.equals(l.getAccountId());
		String label = PAYOUT_LABEL.getOrDefault(terms.payout(), "period");
		List<WealthInterestHistoryEntity> entries = new ArrayList<>();
		for (Map.Entry<LocalDate, BigDecimal> e : new TreeMap<>(totals).entrySet()) {
			LocalDate day = e.getKey();
			if (day.isAfter(through.plusDays(1)) || day.isBefore(through.minusDays(InterestEngine.CORRECTION_WINDOW_DAYS)) || e.getValue().signum() <= 0) {
				continue;
			}
			String text = l.getAccountName() + " FD interest paid" + DOT + label + (cumulative ? DOT + "matured " + day : DOT + "period to " + day) + (elsewhere ? DOT + "from " + l.getBankName() + " FD" : "")
					+ " (app: nightly accrual)";
			entries.add(entry(toId, e.getValue(), day.toString(), text.length() > DESCRIPTION_MAX ? text.substring(0, DESCRIPTION_MAX) : text,
					WealthServiceConstants.INTEREST_REF_CREDIT + l.getProductKey() + ":" + l.getAccountKey() + ":" + day));
		}
		if (!entries.isEmpty()) {
			interestDao.saveEntries(WealthServiceConstants.ACTOR_CRON, userId, entries, WealthServiceConstants.INTEREST_ENTRY_ONCE);
		}
	}

	private static WealthInterestHistoryEntity entry(String accountId, BigDecimal amount, String day, String text, String reference) {
		WealthInterestHistoryEntity e = new WealthInterestHistoryEntity();
		e.setAccountId(accountId);
		e.setAmount(amount);
		e.setOccurredOn(day);
		e.setDescription(text);
		e.setExternalRef(reference);
		return e;
	}

	private static WealthInterestLedgerEntity ledgerRow(WealthInterestLinkEntity l, Row r) {
		WealthInterestLedgerEntity e = new WealthInterestLedgerEntity();
		e.setProvider(l.getProvider());
		e.setProductKey(l.getProductKey());
		e.setAccountKey(l.getAccountKey());
		e.setPartitionKey(l.getPartitionKey());
		e.setAccrualDate(r.date().toString());
		e.setPrincipal(r.principal());
		e.setAnnualRate(r.annualRate());
		e.setDayCount(r.dayCount());
		e.setInterestAmount(r.amount());
		e.setEntryType(r.entryType());
		e.setRevision(r.revision());
		e.setSupersedesId(r.supersedesId());
		e.setSourceRateId(r.rateId());
		e.setSourceUrl(r.sourceUrl());
		e.setCalculationStatus(r.status());
		e.setNotes(r.notes());
		e.setAccountId(l.getAccountId());
		e.setProductId(l.getProductId());
		return e;
	}

	private static LocalDate date(String text) {
		return text == null || text.isBlank() ? null : LocalDate.parse(text);
	}
}

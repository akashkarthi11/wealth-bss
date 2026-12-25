package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.bss.common.model.dao.IfWealthResearchSourceDao;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;
import com.wealth.bss.config.NseFilingClient;
import com.wealth.bss.config.NseFilingClient.Filing;
import com.wealth.bss.config.NseXbrlParser;
import com.wealth.bss.config.NseXbrlParser.Figure;
import com.wealth.bss.config.NseXbrlParser.Statement;
import com.wealth.bss.config.ShareChanges;
import com.wealth.bss.config.ShareChanges.ShareChange;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfDiscover2FinancialsService;
import com.wealth.common.logger.KarthiLogger;

// AI Discover 2: the stored evidence only held a share's newest statement, so growth, margins, return on equity and valuation were "not available". This reads up to 12 recent filings NSE lists for the share
// (each an XBRL document with that period's filed figures) and works the figures out from them: growth against the same quarter a year before, the last four quarters against the four before, a 2-year
// compound rate, margin, return on equity, cash flow against profit, P/E and P/B. Nothing is estimated: a figure that the filings do not allow is simply absent, and what cannot be worked out at all is
// listed under not_computable. Stored as one shared evidence row per share (type financial_history), updated in place when a newer filing appears. Every period is read on the basis of the
// newest one (consolidated or standalone), so two periods are never compared across bases; a filing whose document NSE no longer has gives way to the next filing of that period.
@Service
public class Discover2FinancialsServiceImple implements IfDiscover2FinancialsService {

	private static final KarthiLogger LOGGER = new KarthiLogger(Discover2FinancialsServiceImple.class);
	private static final ObjectMapper MAPPER = new ObjectMapper();
	static final String TYPE = "financial_history";
	// The table takes web addresses only (its url check): NSE's own filings page of the share, marked as the computed history.
	private static final String URL_PREFIX = "https://www.nseindia.com/companies-listing/corporate-integrated-filing?symbol=";
	private static final String URL_MARK = "#results-history";
	private static final int MAX_FILINGS = 12;
	private static final String CHANGES_URL = "https://www.nseindia.com/companies-listing/corporate-filings-actions?symbol=";
	// The list of splits and bonuses is asked for again after this long; the filings read go back about three years, so older changes are in every figure already.
	private static final long CHANGES_FRESH_HOURS = 20;
	private static final int CHANGES_YEARS = 4;
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final long PAUSE_MILLIS = 1500L;
	private static final BigDecimal CRORE = BigDecimal.valueOf(10_000_000L);
	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

	// One filed period; amounts in rupees as filed, eps per share. revenue is the revenue from operations, else the total income (a bank has no revenue from operations).
	record Period(LocalDate end, int months, BigDecimal revenue, BigDecimal profit, BigDecimal pbt, BigDecimal eps, BigDecimal assets, BigDecimal equity, BigDecimal ocf) {
	}

	private final NseFilingClient nse;
	private final IfWealthResearchSourceDao sourceDao;
	private final long pauseMillis;

	@Autowired
	public Discover2FinancialsServiceImple(NseFilingClient nse, IfWealthResearchSourceDao sourceDao) {
		this(nse, sourceDao, PAUSE_MILLIS);
	}

	Discover2FinancialsServiceImple(NseFilingClient nse, IfWealthResearchSourceDao sourceDao, long pauseMillis) {
		this.nse = nse;
		this.sourceDao = sourceDao;
		this.pauseMillis = pauseMillis;
	}

	@Override
	public String collect(String symbol, BigDecimal close) {
		List<List<Filing>> filings = nse.filingsByPeriod(symbol);
		if (filings.isEmpty()) {
			return "no filings";
		}
		String newest = filings.get(0).get(0).periodEnd().toString();
		String basis = filings.get(0).get(0).consolidated();
		LocalDate today = LocalDate.now(IST);
		List<WealthResearchSourceEntity> known = sourceDao.findPackSources(symbol);
		List<ShareChange> changes = shareChanges(symbol, known, today);
		String inForce = ShareChanges.inForce(changes, today);
		for (WealthResearchSourceEntity row : known) {
			ObjectNode stored = TYPE.equals(row.getSourceType()) ? Discover2JobServiceImple.parseObject(row.getEvidence()) : null;
			// a split or bonus since the history was stored makes every earnings-per-share figure in it out of date, so it is worked out again
			if (stored != null && newest.equals(stored.path("latest_period_end").asText("")) && inForce.equals(stored.path("share_changes").asText(""))) {
				return "history up to date";
			}
		}
		List<Period> periods = new ArrayList<>();
		for (List<Filing> choices : filings.subList(0, Math.min(MAX_FILINGS, filings.size()))) {
			Period period = read(choices, basis, changes, today);
			if (period != null) {
				periods.add(period);
			}
		}
		if (periods.isEmpty()) {
			return "no readable filings";
		}
		// on the ex-date itself the close handed in may still be the one of the old share: no P/E or P/B then
		boolean changesToday = changes.stream().anyMatch(change -> change.exDate().equals(today));
		ObjectNode evidence = evidence(periods, changesToday ? null : close, newest);
		evidence.put("share_changes", inForce);
		if (!inForce.isEmpty()) {
			evidence.put("share_changes_note", "Earnings per share filed before a split or bonus are brought to today's share (ex-date x shares for one: " + inForce + "); ? = a demerger, earlier figures per share are left out.");
		}
		evidence.put("basis", basis == null ? "" : basis);
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setTicker(symbol);
		row.setSourceType(TYPE);
		row.setTitle("Filed results history (computed by Wealth from NSE filings) - " + symbol);
		row.setUrl(URL_PREFIX + URLEncoder.encode(symbol, StandardCharsets.UTF_8) + URL_MARK);
		row.setPublisher(WealthServiceConstants.SOURCE_PUBLISHER_NSE);
		row.setPublishedAt(Timestamp.from(Instant.now()));
		row.setExcerpt(periods.size() + " filed periods up to " + newest + "; growth, margin, return on equity and valuation figures worked out from them.");
		row.setEvidence(evidence.toString());
		row.setVerificationStatus(WealthServiceConstants.SOURCE_VERIFIED);
		sourceDao.saveShared(WealthServiceConstants.ACTOR_OWNER, row);
		return "history stored, " + periods.size() + " filings";
	}

	// What NSE lists as splits, bonuses and demergers of the share: the stored list while it is fresh, else asked for again and stored. A refusal is passed on, never taken as "none".
	private List<ShareChange> shareChanges(String symbol, List<WealthResearchSourceEntity> known, LocalDate today) {
		for (WealthResearchSourceEntity row : known) {
			if (ShareChanges.TYPE.equals(row.getSourceType()) && row.getRetrievedAt() != null && row.getRetrievedAt().toInstant().isAfter(Instant.now().minus(CHANGES_FRESH_HOURS, ChronoUnit.HOURS))) {
				return ShareChanges.read(Discover2JobServiceImple.parseObject(row.getEvidence()));
			}
		}
		List<ShareChange> changes = nse.shareChanges(symbol, today.minusYears(CHANGES_YEARS));
		pause();
		ObjectNode evidence = MAPPER.createObjectNode();
		ShareChanges.write(evidence.putArray("changes"), changes);
		evidence.put("since", today.minusYears(CHANGES_YEARS).toString());
		evidence.put("note", "Splits, bonuses and demergers as NSE lists them. shares_for_one = how many shares one old share became; prices and earnings per share from before the ex-date are per old share.");
		WealthResearchSourceEntity row = new WealthResearchSourceEntity();
		row.setTicker(symbol);
		row.setSourceType(ShareChanges.TYPE);
		row.setTitle("Splits, bonuses and demergers - " + symbol);
		row.setUrl(CHANGES_URL + URLEncoder.encode(symbol, StandardCharsets.UTF_8));
		row.setPublisher(WealthServiceConstants.SOURCE_PUBLISHER_NSE);
		row.setPublishedAt(Timestamp.from(Instant.now()));
		row.setExcerpt(changes.isEmpty() ? "No split, bonus or demerger in the last " + CHANGES_YEARS + " years."
				: String.join("; ", changes.stream().map(change -> change.exDate() + ": " + change.subject()).toList()));
		row.setEvidence(evidence.toString());
		row.setVerificationStatus(WealthServiceConstants.SOURCE_VERIFIED);
		sourceDao.saveShared(WealthServiceConstants.ACTOR_OWNER, row);
		return changes;
	}

	// The filed earnings per share brought to the share as it trades today; without them when a demerger lies in between. A result filed after a split already counts the new shares.
	static Period perShareToday(Period period, String filedAt, List<ShareChange> changes, LocalDate today) {
		if (period == null || period.eps() == null || changes.isEmpty()) {
			return period;
		}
		LocalDate filedOn = filedAt == null ? period.end() : Instant.parse(filedAt).atZone(IST).toLocalDate();
		BigDecimal factor = ShareChanges.factor(changes, filedOn, today);
		if (factor != null && factor.compareTo(BigDecimal.ONE) == 0) {
			return period;
		}
		BigDecimal eps = factor == null ? null : period.eps().divide(factor, 4, RoundingMode.HALF_UP);
		return new Period(period.end(), period.months(), period.revenue(), period.profit(), period.pbt(), eps, period.assets(), period.equity(), period.ocf());
	}

	// One period from the first of its filings on the wanted basis that NSE still has and that can be read; null when none is. Another refusal than "not found" is passed on: NSE is then not answering at all.
	private Period read(List<Filing> choices, String basis, List<ShareChange> changes, LocalDate today) {
		for (Filing filing : choices) {
			if (!String.valueOf(basis).equalsIgnoreCase(String.valueOf(filing.consolidated()))) {
				continue;
			}
			try {
				Period period = period(NseXbrlParser.parse(nse.xbrl(filing.xbrlUrl())));
				pause();
				if (period != null) {
					return perShareToday(period, filing.filedAt(), changes, today);
				}
			} catch (NseFilingClient.NotFound e) {
				pause();
			} catch (IllegalArgumentException e) {
				LOGGER.warn("A filing of one share could not be read for the history: " + e.getMessage());
				pause();
			}
		}
		return null;
	}

	private void pause() {
		if (pauseMillis <= 0) {
			return;
		}
		try {
			Thread.sleep(pauseMillis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	static Period period(Statement statement) {
		if (statement.periodEnd() == null) {
			return null;
		}
		int months = statement.periodStart() == null ? 0 : (int) Math.round(ChronoUnit.DAYS.between(statement.periodStart(), statement.periodEnd()) / 30.44);
		BigDecimal revenue = value(statement, "revenue");
		if (revenue == null) {
			revenue = value(statement, "total_income");
		}
		return new Period(statement.periodEnd(), months, revenue, value(statement, "net_profit"), value(statement, "profit_before_tax"), value(statement, "eps"), value(statement, "total_assets"),
				value(statement, "total_equity"), value(statement, "operating_cash_flow"));
	}

	private static BigDecimal value(Statement statement, String field) {
		Figure figure = statement.figures().get(field);
		return figure == null ? null : figure.value();
	}

	// The evidence JSON from the periods (any order) and the latest close. Public figures only; see the class comment for what is worked out.
	static ObjectNode evidence(List<Period> input, BigDecimal close, String latestPeriodEnd) {
		List<Period> periods = new ArrayList<>(input);
		periods.sort(Comparator.comparing(Period::end).reversed());
		ObjectNode evidence = MAPPER.createObjectNode();
		evidence.put("latest_period_end", latestPeriodEnd);
		ArrayNode rows = evidence.putArray("periods");
		for (Period p : periods) {
			ObjectNode node = rows.addObject();
			node.put("period_end", p.end().toString());
			node.put("months", p.months());
			putCrore(node, "revenue_cr", p.revenue());
			putCrore(node, "net_profit_cr", p.profit());
			putCrore(node, "profit_before_tax_cr", p.pbt());
			if (p.eps() != null) {
				node.put("eps", p.eps());
			}
			putCrore(node, "total_assets_cr", p.assets());
			putCrore(node, "total_equity_cr", p.equity());
			putCrore(node, "operating_cash_flow_cr", p.ocf());
		}
		List<Period> quarters = chain(periods);
		ObjectNode metrics = evidence.putObject("metrics");
		metrics.put("quarters_used", quarters.size());
		if (quarters.size() >= 5 && sameQuarterLastYear(quarters.get(0), quarters.get(4))) {
			growth(metrics, "revenue_growth_yoy_pct", quarters.get(0).revenue(), quarters.get(4).revenue());
			growth(metrics, "profit_growth_yoy_pct", quarters.get(0).profit(), quarters.get(4).profit());
		}
		BigDecimal revenue0 = sum(quarters, 0, "revenue");
		BigDecimal revenue1 = sum(quarters, 4, "revenue");
		BigDecimal revenue2 = sum(quarters, 8, "revenue");
		BigDecimal profit0 = sum(quarters, 0, "profit");
		BigDecimal profit1 = sum(quarters, 4, "profit");
		BigDecimal profit2 = sum(quarters, 8, "profit");
		growth(metrics, "ttm_revenue_growth_pct", revenue0, revenue1);
		growth(metrics, "ttm_profit_growth_pct", profit0, profit1);
		cagr(metrics, "revenue_cagr_2y_pct", revenue0, revenue2);
		cagr(metrics, "profit_cagr_2y_pct", profit0, profit2);
		if (revenue0 != null && profit0 != null && revenue0.signum() > 0) {
			metrics.put("net_margin_pct", profit0.multiply(HUNDRED).divide(revenue0, 2, RoundingMode.HALF_UP));
		}
		Period balance = periods.stream().filter(p -> p.equity() != null && p.equity().signum() > 0).findFirst().orElse(null);
		if (balance != null) {
			metrics.put("balance_sheet_as_of", balance.end().toString());
			if (profit0 != null) {
				metrics.put("return_on_equity_pct", profit0.multiply(HUNDRED).divide(balance.equity(), 2, RoundingMode.HALF_UP));
			}
			if (balance.assets() != null && balance.assets().signum() > 0) {
				metrics.put("equity_to_assets_pct", balance.equity().multiply(HUNDRED).divide(balance.assets(), 2, RoundingMode.HALF_UP));
			}
		}
		Period cash = periods.stream().filter(p -> p.ocf() != null && p.profit() != null && p.profit().signum() > 0).findFirst().orElse(null);
		if (cash != null) {
			metrics.put("operating_cash_flow_to_profit", cash.ocf().divide(cash.profit(), 2, RoundingMode.HALF_UP));
			metrics.put("cash_flow_period_end", cash.end().toString());
			metrics.put("cash_flow_period_months", cash.months());
		}
		BigDecimal epsTtm = sum(quarters, 0, "eps");
		Period shared = quarters.stream().filter(p -> p.eps() != null && p.eps().signum() > 0 && p.profit() != null && p.profit().signum() > 0).findFirst().orElse(null);
		BigDecimal shares = shared == null ? null : shared.profit().divide(shared.eps(), MathContext.DECIMAL64);
		if (shares != null) {
			metrics.put("shares_crore", shares.divide(CRORE, 2, RoundingMode.HALF_UP));
		}
		if (close != null && close.signum() > 0) {
			if (epsTtm != null && epsTtm.signum() > 0) {
				metrics.put("pe_ratio", close.divide(epsTtm, 2, RoundingMode.HALF_UP));
			}
			if (shares != null && balance != null) {
				metrics.put("price_to_book", close.multiply(shares).divide(balance.equity(), 2, RoundingMode.HALF_UP));
			}
		}
		ArrayNode missing = evidence.putArray("not_computable");
		missing.add("roce");
		missing.add("debt");
		missing.add("institutional_holdings_split");
		missing.add("auditor_report");
		missing.add("related_party_transactions");
		evidence.put("note", "Computed by Wealth from the figures filed with NSE (amounts in crore of rupees, eps in rupees). A metric that is missing could not be worked out from the filings that were read.");
		evidence.put("source", "NSE Integrated Filing - Financials");
		return evidence;
	}

	// The newest run of 3-month periods that follow each other (about three months apart), newest first.
	static List<Period> chain(List<Period> sorted) {
		List<Period> quarters = new ArrayList<>();
		for (Period p : sorted) {
			if (p.months() != 3) {
				continue;
			}
			if (quarters.isEmpty()) {
				quarters.add(p);
				continue;
			}
			long gap = ChronoUnit.DAYS.between(p.end(), quarters.get(quarters.size() - 1).end());
			if (gap < 80 || gap > 100) {
				break;
			}
			quarters.add(p);
		}
		return quarters;
	}

	private static boolean sameQuarterLastYear(Period now, Period before) {
		long gap = ChronoUnit.DAYS.between(before.end(), now.end());
		return gap >= 355 && gap <= 375;
	}

	// The total of four quarters starting at the offset; null when fewer than four exist or one lacks the figure.
	private static BigDecimal sum(List<Period> quarters, int offset, String field) {
		if (quarters.size() < offset + 4) {
			return null;
		}
		BigDecimal total = BigDecimal.ZERO;
		for (int i = offset; i < offset + 4; i++) {
			Period p = quarters.get(i);
			BigDecimal v = switch (field) {
			case "revenue" -> p.revenue();
			case "profit" -> p.profit();
			default -> p.eps();
			};
			if (v == null) {
				return null;
			}
			total = total.add(v);
		}
		return total;
	}

	private static void growth(ObjectNode metrics, String key, BigDecimal now, BigDecimal before) {
		if (now != null && before != null && before.signum() > 0) {
			metrics.put(key, now.subtract(before).multiply(HUNDRED).divide(before, 2, RoundingMode.HALF_UP));
		}
	}

	// The yearly compound rate over two years; only when both totals are positive.
	private static void cagr(ObjectNode metrics, String key, BigDecimal now, BigDecimal twoYearsAgo) {
		if (now != null && twoYearsAgo != null && now.signum() > 0 && twoYearsAgo.signum() > 0) {
			double rate = Math.sqrt(now.doubleValue() / twoYearsAgo.doubleValue()) - 1;
			metrics.put(key, BigDecimal.valueOf(rate * 100).setScale(2, RoundingMode.HALF_UP));
		}
	}

	private static void putCrore(ObjectNode node, String key, BigDecimal rupees) {
		if (rupees != null) {
			node.put(key, rupees.divide(CRORE, 2, RoundingMode.HALF_UP));
		}
	}
}

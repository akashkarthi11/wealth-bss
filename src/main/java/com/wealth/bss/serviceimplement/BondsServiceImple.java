package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.wealth.bss.common.model.dao.IfWealthBondDao;
import com.wealth.bss.common.model.dao.IfWealthConnectionDao;
import com.wealth.bss.common.model.entity.WealthBondHoldingEntity;
import com.wealth.bss.common.model.entity.WealthBondPartEntity;
import com.wealth.bss.common.model.entity.WealthBondPayoutEntity;
import com.wealth.bss.common.model.entity.WealthConnectionEntity;
import com.wealth.bss.config.BondSchedule;
import com.wealth.bss.config.BondTermsReader;
import com.wealth.bss.config.ExaClient;
import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfBondsService;
import com.wealth.bss.serviceinterface.IfInvestmentsService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.invest.BondDto;
import com.wealth.common.model.dto.invest.BondListDto;
import com.wealth.common.model.dto.invest.BondLookupDto;
import com.wealth.common.model.dto.invest.BondLookupRequestDto;
import com.wealth.common.model.dto.invest.BondPartDto;
import com.wealth.common.model.dto.invest.BondPayoutDto;
import com.wealth.common.model.dto.invest.BondSaveRequestDto;
import com.wealth.common.model.dto.invest.BondTermsDto;
import com.wealth.common.model.dto.invest.HoldingDto;
import com.wealth.common.model.dto.invest.HoldingSaveRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class BondsServiceImple implements IfBondsService {

	private static final KarthiLogger LOGGER = new KarthiLogger(BondsServiceImple.class);
	private static final String PROVIDER_EXA = "exa";
	private static final String ASSET_CLASS_BOND = "bond";
	private static final String STATUS_EXPECTED = "expected";
	private static final String COUPON_FIXED = "fixed";
	private static final String ON_MATURITY = "on_maturity";
	private static final String BY_HAND = " Type the terms by hand.";
	private static final List<String> DAY_COUNTS = List.of(BondSchedule.ACTUAL_ACTUAL, "actual_365");
	private static final List<String> REPAYMENTS = List.of(BondSchedule.AT_MATURITY, "in_parts");
	private static final BigDecimal HUNDRED = new BigDecimal("100");
	private static final BigDecimal FACE_MAX = new BigDecimal("1000000000");
	private static final int RATE_SCALE = 6;
	private static final int MAX_PARTS = 120;
	private static final int MAX_PAYOUT_DAY = 31;
	private static final BigDecimal PARTS_TOLERANCE = new BigDecimal("0.01");
	private static final int QUERY_MIN = 3;
	private static final int QUERY_MAX = 80;
	private static final int PAGES = 6;
	private static final int MAX_YEARS = 100;
	private static final int SOURCE_URL_MAX = 500;
	private static final int SOURCE_URLS_MAX = 10;

	private final IfWealthBondDao wealthBondDao;
	private final IfInvestmentsService investmentsService;
	private final IfRequestContextService requestContextService;
	private final IfWealthConnectionDao connectionDao;
	private final SettingsCipher cipher;
	private final ExaClient exaClient;

	public BondsServiceImple(IfWealthBondDao wealthBondDao, IfInvestmentsService investmentsService, IfRequestContextService requestContextService, IfWealthConnectionDao connectionDao,
			SettingsCipher cipher, ExaClient exaClient) {
		this.wealthBondDao = wealthBondDao;
		this.investmentsService = investmentsService;
		this.requestContextService = requestContextService;
		this.connectionDao = connectionDao;
		this.cipher = cipher;
		this.exaClient = exaClient;
	}

	@Override
	public BondListDto list() {
		String methodName = "list";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		Map<String, List<BondPayoutDto>> payouts = new HashMap<>();
		for (WealthBondPayoutEntity row : wealthBondDao.findPayoutsByUser(userId)) {
			payouts.computeIfAbsent(row.getAccountId() + "/" + row.getInstrumentId(), key -> new ArrayList<>()).add(toPayout(row));
		}
		Map<String, List<BondPartDto>> parts = new HashMap<>();
		for (WealthBondPartEntity row : wealthBondDao.findPartsByUser(userId)) {
			BondPartDto part = new BondPartDto();
			part.setDueOn(row.getDueOn().toString());
			part.setPercent(row.getPercent().stripTrailingZeros().scale() < 0 ? row.getPercent().setScale(0) : row.getPercent().stripTrailingZeros());
			parts.computeIfAbsent(row.getInstrumentId(), key -> new ArrayList<>()).add(part);
		}
		LocalDate today = LocalDate.now(InterestEngine.IST);
		BondListDto result = new BondListDto();
		for (WealthBondHoldingEntity row : wealthBondDao.findBondsByUser(userId)) {
			BondDto bond = new BondDto();
			bond.setAccountId(row.getAccountId());
			bond.setInstrumentId(row.getInstrumentId());
			bond.setName(row.getName());
			bond.setSymbol(row.getSymbol());
			bond.setQuantity(row.getQuantity());
			bond.setBoughtOn(row.getBoughtOn() == null ? null : row.getBoughtOn().toString());
			bond.setTerms(row.getMaturityDate() == null ? null : toTerms(row));
			if (bond.getTerms() != null) {
				bond.getTerms().setParts(parts.getOrDefault(row.getInstrumentId(), new ArrayList<>()));
			}
			bond.setPayouts(payouts.getOrDefault(row.getAccountId() + "/" + row.getInstrumentId(), new ArrayList<>()));
			bond.setSaved(true);
			setNext(bond, today);
			result.getBonds().add(bond);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | bonds=" + result.getBonds().size());
		return result;
	}

	// The key is read from the Exa connection each time, so a key pasted in Settings > Connections works at once.
	@Override
	public BondLookupDto lookup(BondLookupRequestDto request) {
		String methodName = "lookup";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String query = request == null || request.getQuery() == null ? "" : request.getQuery().trim();
		if (query.length() < QUERY_MIN || query.length() > QUERY_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		BondLookupDto result = new BondLookupDto();
		WealthConnectionEntity exa = connectionDao.findAll().stream()
				.filter(row -> PROVIDER_EXA.equals(row.getProvider()) && row.isEnabled() && !blank(row.getCredentialEnc()) && !blank(row.getBaseUrl())).findFirst().orElse(null);
		String key = exa == null ? null : cipher.decrypt(exa.getCredentialEnc());
		if (blank(key)) {
			result.setNote("Exa is not set up: add its key in Settings > Connections." + BY_HAND);
			return result;
		}
		String isin = BondTermsReader.ISIN.matcher(query.toUpperCase(Locale.ROOT)).matches() ? query.toUpperCase(Locale.ROOT) : null;
		String asked = isin == null ? query : isin;
		JsonNode pages;
		try {
			pages = exaClient.search(exa.getBaseUrl(), key, BondTermsReader.searchQuery(asked), PAGES, BondTermsReader.summaryQuestion(asked), BondTermsReader.schema());
		} catch (IllegalStateException e) {
			result.setNote(e.getMessage() + "." + BY_HAND);
			return result;
		}
		for (JsonNode page : pages) {
			result.getSources().add(BondTermsReader.page(page));
		}
		BondTermsReader.agree(result, isin);
		if (!result.isFound()) {
			result.setNote("No page stated the terms of this bond." + BY_HAND);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | pages=" + result.getSources().size() + " found=" + result.isFound());
		return result;
	}

	@Override
	public BondDto save(BondSaveRequestDto request) {
		String methodName = "save";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || request.getHolding() == null || request.getTerms() == null || !ASSET_CLASS_BOND.equals(request.getHolding().getAssetClass())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		HoldingSaveRequestDto holding = request.getHolding();
		LocalDate today = LocalDate.now(InterestEngine.IST);
		BondDto result = new BondDto();
		List<String> problems = result.getProblems();
		BondTermsDto terms = cleaned(request.getTerms(), holding.getName(), problems);
		LocalDate maturity = day(terms.getMaturityDate());
		LocalDate issue = day(terms.getIssueDate());
		LocalDate boughtOn = blank(request.getBoughtOn()) ? today : day(request.getBoughtOn());
		if (holding.getQuantity() == null || holding.getQuantity().signum() <= 0 || holding.getQuantity().doubleValue() > WealthServiceConstants.HOLDING_QUANTITY_MAX) {
			problems.add("Give how many bonds you hold.");
		}
		if (maturity == null) {
			problems.add("Give the maturity date.");
		} else if (maturity.isAfter(today.plusYears(MAX_YEARS))) {
			problems.add("The maturity date is more than " + MAX_YEARS + " years away.");
		}
		if (!blank(terms.getIssueDate()) && issue == null) {
			problems.add("The issue date is not a date.");
		} else if (issue != null && maturity != null && !issue.isBefore(maturity)) {
			problems.add("The issue date must be before the maturity date.");
		}
		List<BondSchedule.Part> parts = cleanedParts(request.getTerms(), terms, issue, maturity, problems);
		if (boughtOn == null) {
			problems.add("The day you bought it is not a date.");
		} else if (boughtOn.isAfter(today)) {
			problems.add("The day you bought it cannot be in the future.");
		} else if (maturity != null && !maturity.isAfter(boughtOn)) {
			problems.add("The maturity date must be after the day you bought it.");
		}
		if (!problems.isEmpty()) {
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | problems=" + problems.size());
			return result;
		}
		BigDecimal rate = terms.getCouponPercent().divide(HUNDRED, RATE_SCALE, RoundingMode.HALF_UP);
		List<BondSchedule.Payout> calendar = BondSchedule.payouts(new BondSchedule.Terms(terms.getFaceValue(), rate, terms.getCouponType(), terms.getPayoutFrequency(), terms.getDayCount(),
				issue, maturity, terms.getRepayment(), parts, terms.getPayoutDay()), holding.getQuantity(), boughtOn);
		if (request.isPreviewOnly()) {
			result.setName(holding.getName());
			result.setSymbol(holding.getSymbol());
			result.setQuantity(holding.getQuantity());
			result.setBoughtOn(boughtOn.toString());
			result.setTerms(terms);
			for (BondSchedule.Payout payout : calendar) {
				BondPayoutDto row = new BondPayoutDto();
				row.setDueOn(payout.dueOn().toString());
				row.setKind(payout.kind());
				row.setExpectedAmount(payout.amount());
				row.setStatus(STATUS_EXPECTED);
				result.getPayouts().add(row);
			}
			setNext(result, today);
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | preview payouts=" + calendar.size());
			return result;
		}
		HoldingDto saved = investmentsService.saveHolding(holding);
		if (saved == null || saved.getInstrumentId() == null) {
			throw new KarthiException(BaseError.HOLDING_INVALID);
		}
		WealthBondHoldingEntity bond = new WealthBondHoldingEntity();
		bond.setAccountId(saved.getAccountId());
		bond.setInstrumentId(saved.getInstrumentId());
		bond.setIsin(terms.getIsin());
		bond.setBoughtOn(Date.valueOf(boughtOn));
		bond.setIssuer(terms.getIssuer());
		bond.setFaceValue(terms.getFaceValue());
		bond.setCouponRate(rate);
		bond.setCouponType(terms.getCouponType());
		bond.setPayoutFrequency(terms.getPayoutFrequency());
		bond.setDayCount(terms.getDayCount());
		bond.setIssueDate(issue == null ? null : Date.valueOf(issue));
		bond.setMaturityDate(Date.valueOf(maturity));
		bond.setRepayment(terms.getRepayment());
		bond.setPayoutDay(terms.getPayoutDay());
		bond.setSecured(terms.getSecured());
		bond.setSeniority(terms.getSeniority());
		bond.setRating(terms.getRating());
		bond.setRatingAgency(terms.getRatingAgency());
		bond.setSourceUrls(terms.getSourceUrls().isEmpty() ? null : String.join("\n", terms.getSourceUrls()));
		for (BondSchedule.Part part : parts) {
			WealthBondPartEntity row = new WealthBondPartEntity();
			row.setDueOn(Date.valueOf(part.dueOn()));
			row.setPercent(part.percent());
			bond.getParts().add(row);
		}
		List<WealthBondPayoutEntity> rows = new ArrayList<>();
		for (BondSchedule.Payout payout : calendar) {
			WealthBondPayoutEntity row = new WealthBondPayoutEntity();
			row.setDueOn(Date.valueOf(payout.dueOn()));
			row.setKind(payout.kind());
			row.setExpectedAmount(payout.amount());
			rows.add(row);
		}
		wealthBondDao.saveBond(WealthServiceConstants.ACTOR_OWNER, bond, rows);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | payouts=" + rows.size());
		return list().getBonds().stream().filter(row -> saved.getAccountId().equals(row.getAccountId()) && saved.getInstrumentId().equals(row.getInstrumentId())).findFirst().orElse(result);
	}

	// A trimmed copy with the defaults filled in (fixed coupon, actual/actual, repaid at maturity; the issuer is the holding's name when left empty). Anything that is not
	// one of the allowed words or is out of range is added to problems.
	private BondTermsDto cleaned(BondTermsDto given, String holdingName, List<String> problems) {
		BondTermsDto terms = new BondTermsDto();
		String isin = trimmed(given.getIsin());
		terms.setIsin(isin == null ? null : isin.toUpperCase(Locale.ROOT));
		if (terms.getIsin() != null && !BondTermsReader.ISIN.matcher(terms.getIsin()).matches()) {
			problems.add("The ISIN has 12 characters, like INE00XL07015.");
		}
		terms.setIssuer(trimmed(given.getIssuer()) == null ? trimmed(holdingName) : trimmed(given.getIssuer()));
		if (terms.getIssuer() == null) {
			problems.add("Give the name of the bond.");
		} else if (terms.getIssuer().length() > BondTermsReader.ISSUER_MAX) {
			problems.add("The issuer's name is too long.");
		}
		terms.setFaceValue(given.getFaceValue());
		if (given.getFaceValue() == null || given.getFaceValue().signum() <= 0 || given.getFaceValue().compareTo(FACE_MAX) > 0) {
			problems.add("Give the face value of one bond.");
		}
		terms.setCouponType(trimmed(given.getCouponType()) == null ? COUPON_FIXED : trimmed(given.getCouponType()));
		boolean zero = BondSchedule.COUPON_ZERO.equals(terms.getCouponType());
		if (!BondTermsReader.COUPON_TYPES.contains(terms.getCouponType())) {
			problems.add("The coupon type must be fixed, floating or zero.");
		}
		terms.setCouponPercent(zero ? BigDecimal.ZERO : given.getCouponPercent());
		if (terms.getCouponPercent() == null || terms.getCouponPercent().signum() < 0 || terms.getCouponPercent().compareTo(HUNDRED) >= 0) {
			terms.setCouponPercent(BigDecimal.ZERO);
			problems.add("Give the coupon rate in percent a year (0 to 100).");
		}
		terms.setPayoutFrequency(trimmed(given.getPayoutFrequency()) == null && zero ? ON_MATURITY : trimmed(given.getPayoutFrequency()));
		if (terms.getPayoutFrequency() == null || !BondTermsReader.FREQUENCIES.contains(terms.getPayoutFrequency())) {
			problems.add("Choose how often the interest is paid.");
		}
		terms.setPayoutDay(given.getPayoutDay());
		if (given.getPayoutDay() != null && (given.getPayoutDay() < 1 || given.getPayoutDay() > MAX_PAYOUT_DAY || ON_MATURITY.equals(terms.getPayoutFrequency()))) {
			terms.setPayoutDay(null);
			problems.add(ON_MATURITY.equals(terms.getPayoutFrequency()) ? "A payout day goes with interest paid every month or longer, not at maturity." : "The payout day is a day of the month, 1 to 31.");
		}
		terms.setDayCount(trimmed(given.getDayCount()) == null ? BondSchedule.ACTUAL_ACTUAL : trimmed(given.getDayCount()));
		if (!DAY_COUNTS.contains(terms.getDayCount())) {
			problems.add("The day count must be actual_actual or actual_365.");
		}
		terms.setRepayment(trimmed(given.getRepayment()) == null ? BondSchedule.AT_MATURITY : trimmed(given.getRepayment()));
		if (!REPAYMENTS.contains(terms.getRepayment())) {
			problems.add("The repayment must be at_maturity or in_parts.");
		}
		terms.setIssueDate(trimmed(given.getIssueDate()));
		terms.setMaturityDate(trimmed(given.getMaturityDate()));
		terms.setSecured(given.getSecured());
		terms.setSeniority(trimmed(given.getSeniority()));
		if (terms.getSeniority() != null && !BondTermsReader.SENIORITIES.contains(terms.getSeniority())) {
			problems.add("The seniority must be senior or subordinated.");
		}
		terms.setRating(trimmed(given.getRating()));
		terms.setRatingAgency(trimmed(given.getRatingAgency()));
		if ((terms.getRating() != null && terms.getRating().length() > BondTermsReader.RATING_MAX)
				|| (terms.getRatingAgency() != null && terms.getRatingAgency().length() > BondTermsReader.AGENCY_MAX)) {
			problems.add("The rating or its agency is too long.");
		}
		if (given.getSourceUrls() != null) {
			for (String url : given.getSourceUrls()) {
				String address = trimmed(url);
				if (address != null && address.length() <= SOURCE_URL_MAX && (address.startsWith("https://") || address.startsWith("http://")) && !address.contains("\n")
						&& terms.getSourceUrls().size() < SOURCE_URLS_MAX) {
					terms.getSourceUrls().add(address);
				}
			}
		}
		return terms;
	}

	// The parts of the principal, oldest first, when the bond repays in parts; empty otherwise. Each day must fall after the issue date (when known) and not after maturity, each
	// percent be above 0 and at most 100, and together they must make 100.
	private static List<BondSchedule.Part> cleanedParts(BondTermsDto given, BondTermsDto terms, LocalDate issue, LocalDate maturity, List<String> problems) {
		List<BondSchedule.Part> parts = new ArrayList<>();
		terms.setParts(new ArrayList<>());
		if (!"in_parts".equals(terms.getRepayment()) || given.getParts() == null || given.getParts().isEmpty()) {
			return parts;
		}
		if (given.getParts().size() > MAX_PARTS) {
			problems.add("At most " + MAX_PARTS + " repayment parts.");
			return parts;
		}
		BigDecimal total = BigDecimal.ZERO;
		for (BondPartDto part : given.getParts()) {
			LocalDate due = part == null ? null : day(part.getDueOn());
			BigDecimal percent = part == null ? null : part.getPercent();
			if (due == null || percent == null || percent.signum() <= 0 || percent.compareTo(HUNDRED) > 0) {
				problems.add("Each repayment part needs a date and a percent above 0 and up to 100.");
				return new ArrayList<>();
			}
			boolean outside = (issue != null && !due.isAfter(issue)) || (maturity != null && due.isAfter(maturity));
			boolean twice = parts.stream().anyMatch(row -> row.dueOn().equals(due));
			if (outside || twice) {
				problems.add(outside ? "A repayment part on " + due + " falls outside the life of the bond." : "Two repayment parts fall on " + due + ".");
				return new ArrayList<>();
			}
			parts.add(new BondSchedule.Part(due, percent.setScale(RATE_SCALE, RoundingMode.HALF_UP)));
			total = total.add(percent);
		}
		if (total.subtract(HUNDRED).abs().compareTo(PARTS_TOLERANCE) > 0) {
			problems.add("The repayment parts add up to " + total.stripTrailingZeros().toPlainString() + "%; they must make 100%.");
			return new ArrayList<>();
		}
		parts.sort(Comparator.comparing(BondSchedule.Part::dueOn));
		for (BondSchedule.Part part : parts) {
			BondPartDto shown = new BondPartDto();
			shown.setDueOn(part.dueOn().toString());
			shown.setPercent(part.percent().stripTrailingZeros());
			terms.getParts().add(shown);
		}
		return parts;
	}

	private BondTermsDto toTerms(WealthBondHoldingEntity row) {
		BondTermsDto terms = new BondTermsDto();
		terms.setIsin(row.getIsin());
		terms.setIssuer(row.getIssuer());
		terms.setFaceValue(row.getFaceValue());
		BigDecimal percent = row.getCouponRate() == null ? null : row.getCouponRate().multiply(HUNDRED).stripTrailingZeros();
		terms.setCouponPercent(percent != null && percent.scale() < 0 ? percent.setScale(0) : percent);
		terms.setCouponType(row.getCouponType());
		terms.setPayoutFrequency(row.getPayoutFrequency());
		terms.setDayCount(row.getDayCount());
		terms.setIssueDate(row.getIssueDate() == null ? null : row.getIssueDate().toString());
		terms.setMaturityDate(row.getMaturityDate().toString());
		terms.setRepayment(row.getRepayment());
		terms.setPayoutDay(row.getPayoutDay());
		terms.setSecured(row.getSecured());
		terms.setSeniority(row.getSeniority());
		terms.setRating(row.getRating());
		terms.setRatingAgency(row.getRatingAgency());
		if (!blank(row.getSourceUrls())) {
			terms.setSourceUrls(new ArrayList<>(List.of(row.getSourceUrls().split("\n"))));
		}
		terms.setConfirmedAt(row.getConfirmedAt());
		return terms;
	}

	private BondPayoutDto toPayout(WealthBondPayoutEntity row) {
		BondPayoutDto payout = new BondPayoutDto();
		payout.setId(row.getId());
		payout.setDueOn(row.getDueOn().toString());
		payout.setKind(row.getKind());
		payout.setExpectedAmount(row.getExpectedAmount());
		payout.setStatus(row.getStatus());
		payout.setReceivedAmount(row.getReceivedAmount());
		payout.setTdsAmount(row.getTdsAmount());
		payout.setReceivedOn(row.getReceivedOn() == null ? null : row.getReceivedOn().toString());
		return payout;
	}

	// The first day from today on with a payout still expected, and everything expected that day (on the maturity date: the last interest and the principal).
	private void setNext(BondDto bond, LocalDate today) {
		String from = today.toString();
		for (BondPayoutDto payout : bond.getPayouts()) {
			boolean open = STATUS_EXPECTED.equals(payout.getStatus()) && payout.getDueOn().compareTo(from) >= 0;
			if (open && bond.getNextPayoutOn() == null) {
				bond.setNextPayoutOn(payout.getDueOn());
				bond.setNextPayoutAmount(payout.getExpectedAmount());
			} else if (open && bond.getNextPayoutOn().equals(payout.getDueOn())) {
				bond.setNextPayoutAmount(bond.getNextPayoutAmount().add(payout.getExpectedAmount()));
			}
		}
	}

	private static LocalDate day(String value) {
		String day = BondTermsReader.day(value);
		return day == null ? null : LocalDate.parse(day);
	}

	private static String trimmed(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
	}
}

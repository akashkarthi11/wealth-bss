package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthInterestDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthInterestLinkEntity;
import com.wealth.bss.common.model.entity.WealthInterestRateEntity;
import com.wealth.bss.common.model.entity.WealthInterestSetupEntity;
import com.wealth.bss.config.InterestEngine;
import com.wealth.bss.config.InterestEngine.Period;
import com.fasterxml.jackson.core.type.TypeReference;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfInterestAccrualService;
import com.wealth.bss.serviceinterface.IfInterestAccrualService.Outcome;
import com.wealth.bss.serviceinterface.IfInterestService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.account.FdTermsDto;
import com.wealth.common.model.dto.interest.InterestAccountRequestDto;
import com.wealth.common.model.dto.interest.InterestAccountResultDto;
import com.wealth.common.model.dto.interest.InterestDayDto;
import com.wealth.common.model.dto.interest.InterestHistoryDto;
import com.wealth.common.model.dto.interest.InterestSourceDto;
import com.wealth.common.model.dto.interest.InterestUnlinkedDto;
import com.wealth.common.model.dto.interest.InterestViewDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class InterestServiceImple implements IfInterestService {

	private static final KarthiLogger LOGGER = new KarthiLogger(InterestServiceImple.class);

	private static final Pattern ID_SHAPE = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
	private static final BigDecimal RATE_TOLERANCE = new BigDecimal("0.000000001");
	private static final List<String> RECORD_MODES = List.of(WealthServiceConstants.INTEREST_RECORD_DAY, WealthServiceConstants.INTEREST_RECORD_MONTH);

	private final IfWealthInterestDao interestDao;
	private final IfWealthAccountDao accountDao;
	private final IfInterestAccrualService accrual;
	private final IfNexusReadService nexusReadService;
	private final Clock clock;

	@Autowired
	public InterestServiceImple(IfWealthInterestDao interestDao, IfWealthAccountDao accountDao, IfInterestAccrualService accrual, IfNexusReadService nexusReadService) {
		this(interestDao, accountDao, accrual, nexusReadService, Clock.system(InterestEngine.IST));
	}

	InterestServiceImple(IfWealthInterestDao interestDao, IfWealthAccountDao accountDao, IfInterestAccrualService accrual, IfNexusReadService nexusReadService, Clock clock) {
		this.interestDao = interestDao;
		this.accountDao = accountDao;
		this.accrual = accrual;
		this.nexusReadService = nexusReadService;
		this.clock = clock;
	}

	private static List<String> payable() {
		List<String> list = new ArrayList<>();
		list.add(WealthServiceConstants.INTEREST_FREQ_DAILY);
		list.addAll(InterestEngine.FREQ_MONTHS.keySet());
		return list;
	}

	// ---- the screen ----

	@Override
	public InterestViewDto view() {
		// Not worked out on every call: kept for hours, one copy a day, and dropped when the transactions, a balance or an interest source change (rules 10).
		return nexusReadService.remember(WealthServiceConstants.NEXUS_READ_INTEREST, InterestEngine.istDay(clock.instant()).toString(),
				Duration.ofHours(WealthServiceConstants.NEXUS_MEMO_ALERTS_INTEREST_HOURS), new TypeReference<InterestViewDto>() {
				}, this::buildView);
	}

	private InterestViewDto buildView() {
		LOGGER.info(WealthServiceConstants.ENTERING + "view");
		String userId = RequestHeaderUtil.getUserId();
		LocalDate today = InterestEngine.istDay(clock.instant());
		String month = today.toString().substring(0, 7);
		InterestViewDto view = new InterestViewDto();
		view.setMonth(month);
		view.setToday(today.toString());
		List<InterestSourceDto> sources = new ArrayList<>();
		for (WealthInterestLinkEntity row : interestDao.findOverview(userId, month)) {
			sources.add(source(userId, row, today));
		}
		view.setSources(sources);
		List<InterestDayDto> days = new ArrayList<>();
		interestDao.findDays(userId, today.minusDays(WealthServiceConstants.INTEREST_DAYS_SHOWN).toString()).forEach(d -> {
			InterestDayDto dto = new InterestDayDto();
			dto.setDay(d.getDay());
			dto.setAccountId(d.getAccountId());
			dto.setAmount(d.getAmount());
			days.add(dto);
		});
		view.setDays(days);
		List<InterestUnlinkedDto> unlinked = new ArrayList<>();
		for (WealthAccountEntity a : interestDao.findUnlinked(userId)) {
			InterestUnlinkedDto dto = new InterestUnlinkedDto();
			dto.setAccountId(a.getId());
			dto.setBankName(a.getBankName());
			dto.setAccountName(a.getAccountName());
			dto.setMaskedIdentifier(a.getMaskedIdentifier());
			dto.setSubtypeCode(a.getSubtypeCode());
			unlinked.add(dto);
		}
		view.setUnlinked(unlinked);
		List<InterestHistoryDto> history = new ArrayList<>();
		interestDao.findHistory(userId).forEach(h -> {
			InterestHistoryDto dto = new InterestHistoryDto();
			dto.setId(h.getId());
			dto.setAmount(h.getAmount());
			dto.setOccurredOn(h.getOccurredOn());
			dto.setDescription(h.getDescription());
			dto.setAccountId(h.getAccountId());
			dto.setAccount(h.getAccount());
			dto.setExternalRef(h.getExternalRef());
			history.add(dto);
		});
		view.setHistory(history);
		view.setFrequencies(payable());
		view.setFdPayouts(WealthServiceConstants.FD_PAYOUTS);
		view.setFdCompoundings(WealthServiceConstants.FD_COMPOUNDING);
		view.setRecordModes(RECORD_MODES);
		view.setOwnMaxAgeDays(WealthServiceConstants.INTEREST_OWN_MAX_AGE_DAYS);
		return view;
	}

	private InterestSourceDto source(String userId, WealthInterestLinkEntity r, LocalDate today) {
		InterestSourceDto s = new InterestSourceDto();
		boolean fd = InterestEngine.KIND_FD.equals(InterestEngine.accountKind(r.getSubtypeCode(), r.getProductKey(), r.getAccountName()));
		s.setAccountId(r.getAccountId());
		s.setBankName(r.getBankName());
		s.setAccountName(r.getAccountName());
		s.setMaskedIdentifier(r.getMaskedIdentifier());
		s.setSubtypeCode(r.getSubtypeCode());
		s.setKind(fd ? InterestEngine.KIND_FD : InterestEngine.KIND_SAVINGS);
		s.setProductKey(r.getProductKey());
		s.setProvider(r.getProvider());
		s.setCreditFrequency(r.getCreditFrequency());
		s.setCreditAnchor(r.getCreditAnchor());
		s.setBalanceMaxAgeDays(r.getBalanceMaxAgeDays());
		s.setPaused(Boolean.TRUE.equals(r.getPaused()));
		s.setOwn(Boolean.TRUE.equals(r.getOwn()));
		s.setRecordMode(r.getRecordMode());
		s.setRatePercent(r.getRate() == null ? null : percent(r.getRate()));
		s.setRateFrom(r.getRateFrom());
		s.setLastAccrual(r.getLastAccrual());
		s.setAccruedMonth(r.getAccruedMonth());
		s.setAccruedTotal(r.getAccruedTotal());
		s.setCreditedTotal(r.getCreditedTotal());
		s.setBalance(r.getBalance());
		s.setBalanceAsOf(r.getBalanceAsOf());
		s.setFdPrincipal(r.getFdPrincipal());
		s.setFdBookedOn(r.getFdBookedOn());
		s.setFdMaturityOn(r.getFdMaturityOn());
		s.setFdPayout(r.getFdPayout());
		s.setFdCompounding(r.getFdCompounding());
		s.setPayoutAccountId(r.getPayoutAccountId());
		s.setPayoutAccount(r.getPayoutAccount());
		if (fd) {
			depositPeriod(userId, r, s, today);
		} else {
			savingsPeriod(userId, r, s, today);
		}
		return s;
	}

	// A deposit shows nothing earned until its terms are complete. Then: the open payout period (the last ends the day before maturity), or the maturity day for a cumulative deposit.
	private void depositPeriod(String userId, WealthInterestLinkEntity r, InterestSourceDto s, LocalDate today) {
		boolean complete = r.getFdPrincipal() != null && r.getFdPrincipal().signum() > 0 && r.getFdBookedOn() != null && r.getFdMaturityOn() != null && r.getFdPayout() != null;
		if (!complete) {
			s.setStatus("pending_terms");
			s.setLastAccrual(null);
			s.setAccruedMonth(BigDecimal.ZERO);
			s.setAccruedTotal(BigDecimal.ZERO);
			return;
		}
		LocalDate booked = LocalDate.parse(r.getFdBookedOn());
		LocalDate maturity = LocalDate.parse(r.getFdMaturityOn());
		Integer n = r.getLinkFrequency() != null && !InterestEngine.PAYOUT_CUMULATIVE.equals(r.getFdPayout()) ? InterestEngine.FREQ_MONTHS.get(r.getFdPayout()) : null;
		boolean matured = !maturity.isAfter(today);
		Period p = n != null && !matured ? InterestEngine.periodHolding(booked, n, today) : null;
		if (p != null && !p.end().isBefore(maturity)) {
			p = new Period(p.start(), maturity.minusDays(1));
		}
		LocalDate next = p != null ? p.end() : r.getLinkFrequency() != null && InterestEngine.PAYOUT_CUMULATIVE.equals(r.getFdPayout()) && !matured ? maturity : null;
		s.setPeriodStart(p == null ? null : p.start().toString());
		s.setPeriodEnd(p == null ? null : p.end().toString());
		s.setNextCredit(next == null ? null : next.toString());
		if (p != null || next != null) {
			s.setPeriodAccrued(InterestEngine.round2(interestDao.sumLedger(userId, r.getAccountId(), r.getProductKey(), p != null ? p.start().toString() : booked.toString(),
					p != null ? p.end().toString() : today.toString())));
		}
	}

	private void savingsPeriod(String userId, WealthInterestLinkEntity r, InterestSourceDto s, LocalDate today) {
		s.setMaxAgeDays(r.getBalanceMaxAgeDays() != null && r.getBalanceMaxAgeDays() > 0 ? r.getBalanceMaxAgeDays() : InterestEngine.STALE_PRINCIPAL_DAYS);
		Integer months = InterestEngine.FREQ_MONTHS.get(r.getCreditFrequency());
		if (months == null) {
			s.setNextCredit(WealthServiceConstants.INTEREST_FREQ_DAILY.equals(r.getCreditFrequency()) ? today.toString() : null);
			return;
		}
		LocalDate anchor = r.getCreditAnchor() == null ? InterestEngine.DEFAULT_ANCHOR : LocalDate.parse(r.getCreditAnchor());
		Period p = InterestEngine.periodHolding(anchor, months, today);
		if (p == null) {
			s.setPeriodAccrued(BigDecimal.ZERO);
			return;
		}
		s.setPeriodStart(p.start().toString());
		s.setPeriodEnd(p.end().toString());
		s.setNextCredit(p.end().toString());
		s.setPeriodAccrued(InterestEngine.round2(interestDao.sumLedger(userId, r.getAccountId(), r.getProductKey(), p.start().toString(), p.end().toString())));
	}

	private static BigDecimal percent(BigDecimal rate) {
		BigDecimal pct = rate.movePointRight(2).stripTrailingZeros();
		return pct.scale() < 0 ? pct.setScale(0) : pct;
	}

	// ---- set-up ----

	@Override
	public InterestAccountResultDto updateAccount(InterestAccountRequestDto request) {
		LOGGER.info(WealthServiceConstants.ENTERING + "updateAccount");
		if (request == null || request.getAccountId() == null || !ID_SHAPE.matcher(request.getAccountId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		PaginationDto find = new PaginationDto();
		find.setUserId(userId);
		find.setId(request.getAccountId());
		WealthAccountEntity account = accountDao.findById(find);
		if (account == null || !WealthServiceConstants.ACCOUNT_ACTIVE.equals(account.getStatus())) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		LocalDate today = InterestEngine.istDay(clock.instant());
		boolean deposit = WealthServiceConstants.SUBTYPE_FIXED_DEPOSIT.equals(account.getSubtypeCode());
		if (!deposit && !WealthServiceConstants.SUBTYPE_SAVINGS.equals(account.getSubtypeCode()) && !WealthServiceConstants.SUBTYPE_CURRENT.equals(account.getSubtypeCode())) {
			throw new KarthiException(BaseError.INTEREST_ACCOUNT_INVALID);
		}
		WealthInterestSetupEntity setup = new WealthInterestSetupEntity();
		setup.setActor(WealthServiceConstants.ACTOR_OWNER);
		setup.setUserId(userId);
		setup.setAccountId(account.getId());
		setup.setBankName(account.getBankName());
		setup.setPaused(Boolean.TRUE.equals(request.getPaused()));
		BigDecimal pct = request.getAnnualRatePercent();
		if (pct != null && (pct.signum() <= 0 || pct.compareTo(HUNDRED) > 0)) {
			throw new KarthiException(BaseError.INTEREST_RATE_INVALID);
		}
		BigDecimal annual = pct == null ? null : pct.setScale(6, RoundingMode.HALF_UP).movePointLeft(2);
		LocalDate rateStart = day(request.getEffectiveFrom());
		if (deposit) {
			depositSetup(userId, account, request, setup, today);
		} else {
			savingsSetup(request, setup, today);
		}
		WealthInterestLinkEntity link = interestDao.findLinkOf(account.getId());
		InterestAccountResultDto result = new InterestAccountResultDto();
		result.setAccountId(account.getId());
		if (link == null) {
			if (annual == null) {
				throw new KarthiException(BaseError.INTEREST_RATE_INVALID);
			}
			String productKey = WealthServiceConstants.INTEREST_PRODUCT_PREFIX + account.getId();
			// A new account's rate also covers the last 90 days so its recorded balances earn at once; a deposit's covers it from the day it was booked.
			LocalDate from = rateStart != null ? rateStart : deposit ? LocalDate.parse(setup.getFdBookedOn()) : today.minusDays(InterestEngine.MAX_CATCH_UP_DAYS);
			setup.setProductKey(productKey);
			setup.setAnnualRate(annual);
			setup.setRateFrom(from.toString());
			if (!deposit && setup.getRecordMode() == null) {
				setup.setRecordMode(WealthServiceConstants.INTEREST_RECORD_DAY);
			}
			if (!deposit && setup.getBalanceMaxAgeDays() == null) {
				setup.setBalanceMaxAgeDays(WealthServiceConstants.INTEREST_OWN_MAX_AGE_DAYS);
			}
			if (!interestDao.createSource(setup)) {
				throw new KarthiException(BaseError.INTEREST_ACCOUNT_INVALID);
			}
			result.setCreated(true);
			result.setProductKey(productKey);
			result.setRateFrom(from.toString());
			result.setRatePercent(pct == null ? null : percent(annual));
		} else {
			setup.setProductKey(link.getProductKey());
			setup.setProductId(link.getProductId());
			setup.setOwnProduct(userId.equals(link.getProductOwner()));
			result.setProductKey(link.getProductKey());
			if (annual != null) {
				changeRate(setup, link, annual, rateStart != null ? rateStart : today, result);
			}
			interestDao.updateSource(setup);
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INTEREST, userId);
		preview(userId, account.getId(), setup.isPaused(), result);
		return result;
	}

	// A new rate period: only for a product of the user's own, starting after the open period began; the open period is closed the day before.
	private void changeRate(WealthInterestSetupEntity setup, WealthInterestLinkEntity link, BigDecimal annual, LocalDate from, InterestAccountResultDto result) {
		if (!setup.isOwnProduct()) {
			throw new KarthiException(BaseError.INTEREST_RATE_FIXED);
		}
		WealthInterestRateEntity open = interestDao.findOpenRate(link.getProductKey());
		if (open != null && open.getAnnualRate().subtract(annual).abs().compareTo(RATE_TOLERANCE) <= 0) {
			return;
		}
		if (open != null && !from.isAfter(LocalDate.parse(open.getEffectiveFrom()))) {
			throw new KarthiException(BaseError.INTEREST_RATE_START_INVALID);
		}
		setup.setAnnualRate(annual);
		setup.setRateFrom(from.toString());
		setup.setOpenRateId(open == null ? null : open.getId());
		setup.setCloseNote(" [closed: the owner set " + percent(annual).toPlainString() + "% from " + from + "]");
		result.setRateFrom(from.toString());
		result.setRatePercent(percent(annual));
		result.setPreviousPercent(open == null ? null : percent(open.getAnnualRate()));
	}

	// A savings or current account: how often the interest is paid, from which day the periods count, how old a balance may be, and how a daily account is recorded.
	private void savingsSetup(InterestAccountRequestDto request, WealthInterestSetupEntity setup, LocalDate today) {
		String freq = request.getCreditFrequency();
		if (freq == null || !payable().contains(freq)) {
			throw new KarthiException(BaseError.INTEREST_FREQUENCY_INVALID);
		}
		setup.setCreditFrequency(freq);
		if (!WealthServiceConstants.INTEREST_FREQ_DAILY.equals(freq)) {
			LocalDate anchor = day(request.getCreditAnchor());
			if (anchor == null) {
				anchor = today.withDayOfMonth(1);
			}
			if (anchor.isAfter(today.plusDays(WealthServiceConstants.INTEREST_START_AHEAD_DAYS))) {
				throw new KarthiException(BaseError.INTEREST_DATE_INVALID);
			}
			setup.setCreditAnchor(anchor.toString());
		}
		Integer maxAge = request.getBalanceMaxAgeDays();
		if (maxAge != null && (maxAge < 1 || maxAge > WealthServiceConstants.INTEREST_MAX_AGE_LIMIT)) {
			throw new KarthiException(BaseError.INTEREST_SETTING_INVALID);
		}
		setup.setBalanceMaxAgeDays(maxAge);
		String mode = request.getRecordMode() == null || request.getRecordMode().isBlank() ? null : request.getRecordMode();
		if (mode != null && !RECORD_MODES.contains(mode)) {
			throw new KarthiException(BaseError.INTEREST_SETTING_INVALID);
		}
		setup.setRecordMode(mode);
	}

	// A deposit: its terms (amount, booked on, matures on, how the interest is paid, compounding for a cumulative one) and, for a payout, the account it is paid into.
	private void depositSetup(String userId, WealthAccountEntity cur, InterestAccountRequestDto request, WealthInterestSetupEntity setup, LocalDate today) {
		FdTermsDto t = request.getFdTerms() == null ? new FdTermsDto() : request.getFdTerms();
		BigDecimal principal = t.getPrincipal() != null ? t.getPrincipal() : cur.getFdPrincipal();
		LocalDate booked = t.getBookedOn() != null ? fromRequest(t.getBookedOn()) : fromStored(cur.getFdBookedOn());
		LocalDate maturity = t.getMaturityOn() != null ? fromRequest(t.getMaturityOn()) : fromStored(cur.getFdMaturityOn());
		String payout = t.getPayout() != null && !t.getPayout().isBlank() ? t.getPayout() : cur.getFdPayout();
		if (principal == null || principal.signum() <= 0 || principal.compareTo(BigDecimal.valueOf(WealthServiceConstants.INTEREST_FD_AMOUNT_MAX)) > 0 || booked == null || maturity == null
				|| !maturity.isAfter(booked) || payout == null || !WealthServiceConstants.FD_PAYOUTS.contains(payout)) {
			throw new KarthiException(BaseError.FD_TERMS_INVALID);
		}
		if (booked.isAfter(today.plusDays(WealthServiceConstants.INTEREST_START_AHEAD_DAYS))) {
			throw new KarthiException(BaseError.INTEREST_DATE_INVALID);
		}
		boolean cumulative = InterestEngine.PAYOUT_CUMULATIVE.equals(payout);
		String compounding = !cumulative ? "simple" : t.getCompounding() != null && !t.getCompounding().isBlank() ? t.getCompounding()
				: cur.getFdCompounding() != null && WealthServiceConstants.FD_COMPOUNDING.contains(cur.getFdCompounding()) ? cur.getFdCompounding() : "quarterly";
		if (!WealthServiceConstants.FD_COMPOUNDING.contains(compounding)) {
			throw new KarthiException(BaseError.FD_TERMS_INVALID);
		}
		if (!cumulative) {
			String to = request.getPayoutAccountId();
			if (to == null || !ID_SHAPE.matcher(to).matches() || !interestDao.isPayoutAccount(userId, to)) {
				throw new KarthiException(BaseError.INTEREST_PAYOUT_INVALID);
			}
			setup.setPayoutAccountId(to);
		}
		setup.setFdPrincipal(principal);
		setup.setFdBookedOn(booked.toString());
		setup.setFdMaturityOn(maturity.toString());
		setup.setFdPayout(payout);
		setup.setFdCompounding(compounding);
		setup.setCreditFrequency(cumulative ? WealthServiceConstants.INTEREST_FREQ_ON_MATURITY : payout);
		setup.setCreditAnchor(booked.toString());
	}

	// What the nightly job will work out for the account now. Nothing is written; a failure of the preview does not undo the save.
	private void preview(String userId, String accountId, boolean paused, InterestAccountResultDto result) {
		if (paused) {
			result.setPreviewStatus("paused");
			return;
		}
		try {
			Outcome outcome = accrual.preview(userId, accountId);
			if (outcome != null) {
				result.setPreviewStatus(outcome.status());
				result.setPreviewRows(outcome.rowsPlanned());
				result.setPreviewTotal(outcome.interestTotal());
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The interest preview failed (" + e.getClass().getSimpleName() + ")");
		}
	}

	private static LocalDate day(String text) {
		if (text == null || text.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(text.trim());
		} catch (DateTimeParseException e) {
			throw new KarthiException(BaseError.INTEREST_DATE_INVALID);
		}
	}

	// A date that came in a request is midnight UTC of the day written; one read from the database is the server's own midnight.
	private static LocalDate fromRequest(Date date) {
		return date.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
	}

	private static LocalDate fromStored(Date date) {
		if (date == null) {
			return null;
		}
		return date instanceof java.sql.Date sql ? sql.toLocalDate() : date.toInstant().atZone(InterestEngine.IST).toLocalDate();
	}
}

package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthTaxDao;
import com.wealth.bss.common.model.entity.WealthTaxRuleEntity;
import com.wealth.bss.config.TaxEngine;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfTaxService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.tax.TaxAdvanceDto;
import com.wealth.common.model.dto.tax.TaxIncomeLineDto;
import com.wealth.common.model.dto.tax.TaxInputsDto;
import com.wealth.common.model.dto.tax.TaxRegimeDto;
import com.wealth.common.model.dto.tax.TaxRequestDto;
import com.wealth.common.model.dto.tax.TaxSummaryDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class TaxServiceImple implements IfTaxService {

	private static final KarthiLogger LOGGER = new KarthiLogger(TaxServiceImple.class);
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String REGIME_NEW = "new";
	private static final String REGIME_OLD = "old";

	private final IfWealthTaxDao taxDao;

	public TaxServiceImple(IfWealthTaxDao taxDao) {
		this.taxDao = taxDao;
	}

	@Override
	public TaxSummaryDto summary(TaxRequestDto request) {
		return build(RequestHeaderUtil.getUserId(), year(request == null ? 0 : request.getTaxYear()));
	}

	@Override
	public TaxSummaryDto saveInputs(TaxInputsDto request) {
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		int taxYear = year(request.getTaxYear());
		for (BigDecimal amount : amounts(request)) {
			if (amount != null && (amount.signum() < 0 || amount.compareTo(WealthServiceConstants.TAX_AMOUNT_MAX) > 0)) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
		}
		String userId = RequestHeaderUtil.getUserId();
		taxDao.saveInputs(userId, request);
		return build(userId, taxYear);
	}

	@Override
	public TaxSummaryDto saveHoldingDate(com.wealth.common.model.dto.tax.TaxHoldingDateDto request) {
		if (request == null || request.getAccountId() == null || !request.getAccountId().matches(WealthServiceConstants.UUID_PATTERN) || request.getInstrumentId() == null
				|| !request.getInstrumentId().matches(WealthServiceConstants.UUID_PATTERN)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		int taxYear = year(request.getTaxYear());
		LocalDate day = null;
		if (request.getBoughtOn() != null && !request.getBoughtOn().isBlank()) {
			try {
				day = LocalDate.parse(request.getBoughtOn().trim());
			} catch (java.time.format.DateTimeParseException e) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			if (day.isAfter(LocalDate.now(ZoneId.of(WealthServiceConstants.REWARD_ZONE))) || day.isBefore(WealthServiceConstants.TAX_EARLIEST_BUY_DAY)) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
		}
		String userId = RequestHeaderUtil.getUserId();
		if (!taxDao.saveBoughtOn(userId, request.getAccountId(), request.getInstrumentId(), day)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return build(userId, taxYear);
	}

	private static List<BigDecimal> amounts(TaxInputsDto i) {
		return java.util.Arrays.asList(i.getGrossSalary(), i.getTdsSalary(), i.getProfessionalTax(), i.getHraExemption(), i.getTdsOther(), i.getAdvanceTaxPaid(), i.getDeduction80c(),
				i.getDeduction80d(), i.getDeduction80ccd1b(), i.getHomeLoanInterest(), i.getDeductionOther(), i.getStcgEquity(), i.getLtcgEquity(), i.getStcgOther(), i.getLtcgOther());
	}

	private static int year(int requested) {
		if (!WealthServiceConstants.TAX_YEARS.contains(requested)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return requested;
	}

	private TaxSummaryDto build(String userId, int taxYear) {
		String methodName = "tax summary";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		LocalDate from = LocalDate.of(taxYear, WealthServiceConstants.TAX_START_MONTH, 1);
		LocalDate to = from.plusYears(1).minusDays(1);
		TaxEngine.Rules newRules = null;
		TaxEngine.Rules oldRules = null;
		boolean verified = true;
		for (WealthTaxRuleEntity row : taxDao.findRules(taxYear)) {
			verified = verified && row.isVerified();
			if (REGIME_NEW.equals(row.getRegime())) {
				newRules = parse(row.getRules());
			} else if (REGIME_OLD.equals(row.getRegime())) {
				oldRules = parse(row.getRules());
			}
		}
		if (newRules == null || oldRules == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}

		TaxInputsDto inputs = taxDao.findInputs(userId, taxYear);
		if (inputs == null) {
			inputs = new TaxInputsDto();
		}
		inputs.setTaxYear(taxYear);

		TaxSummaryDto summary = new TaxSummaryDto();
		summary.setTaxYear(taxYear);
		summary.setLabel(taxYear + "-" + String.format("%02d", (taxYear + 1) % 100));
		summary.setFromDay(from.toString());
		summary.setToDay(to.toString());
		summary.setYears(WealthServiceConstants.TAX_YEARS);
		summary.setInputs(inputs);
		summary.setRatesVerified(verified);

		BigDecimal salaryCredits = BigDecimal.ZERO;
		BigDecimal interest = BigDecimal.ZERO;
		BigDecimal dividends = BigDecimal.ZERO;
		BigDecimal unsorted = BigDecimal.ZERO;
		BigDecimal other = BigDecimal.ZERO;
		int salaryCount = 0;
		int interestCount = 0;
		int dividendCount = 0;
		int unsortedCount = 0;
		int otherCount = 0;
		for (TaxIncomeLineDto row : taxDao.findIncomeByCategory(userId, from, to)) {
			String category = row.getLabel() == null ? "" : row.getLabel().trim().toLowerCase(Locale.ROOT);
			if (category.equals("salary") || category.equals("bonus")) {
				salaryCredits = salaryCredits.add(row.getAmount());
				salaryCount += row.getCount();
			} else if (category.contains("interest")) {
				interest = interest.add(row.getAmount());
				interestCount += row.getCount();
			} else if (category.equals("dividend")) {
				dividends = dividends.add(row.getAmount());
				dividendCount += row.getCount();
			} else if (category.equals("bank sms") || category.equals("bank statement") || category.equals("bank alert")) {
				unsorted = unsorted.add(row.getAmount());
				unsortedCount += row.getCount();
			} else {
				other = other.add(row.getAmount());
				otherCount += row.getCount();
			}
		}
		TaxIncomeLineDto bond = taxDao.findBondInterest(userId, from, to);
		BigDecimal bondInterest = bond == null || bond.getAmount() == null ? BigDecimal.ZERO : bond.getAmount();
		int bondCount = bond == null ? 0 : bond.getCount();

		boolean estimate = inputs.getGrossSalary() == null;
		BigDecimal salary = estimate ? salaryCredits : inputs.getGrossSalary();
		summary.setSalaryEstimate(estimate);
		summary.getIncomeLines().add(line("salary", "Salary and bonus", estimate ? "Take-home pay credited; enter your gross salary below for the exact figure" : "Credited " + salaryCredits.toPlainString() + "; the gross you entered is used", salaryCredits, salaryCount, true));
		summary.getIncomeLines().add(line("interest", "Interest", "Savings and deposit interest credited", interest, interestCount, true));
		summary.getIncomeLines().add(line("bond", "Bond interest", "Coupons received", bondInterest, bondCount, true));
		summary.getIncomeLines().add(line("dividend", "Dividends", "Taxed at your slab", dividends, dividendCount, true));
		summary.getIncomeLines().add(line("unsorted", "Not sorted yet", "Bank credits not yet given a category: not counted until you sort them", unsorted, unsortedCount, false));
		summary.getIncomeLines().add(line("other", "Not income", "Refunds, cashback, repayments, transfers", other, otherCount, false));
		summary.setUnsortedAmount(unsorted);
		summary.setUnsortedCount(unsortedCount);

		BigDecimal otherIncome = interest.add(dividends).add(bondInterest);
		BigDecimal chapterVia = cap(inputs.getDeduction80c(), WealthServiceConstants.TAX_CAP_80C).add(cap(inputs.getDeduction80d(), WealthServiceConstants.TAX_CAP_80D))
				.add(cap(inputs.getDeduction80ccd1b(), WealthServiceConstants.TAX_CAP_80CCD1B)).add(cap(inputs.getHomeLoanInterest(), WealthServiceConstants.TAX_CAP_HOME_LOAN)).add(nz(inputs.getDeductionOther()));
		BigDecimal exemptions = nz(inputs.getHraExemption()).add(nz(inputs.getProfessionalTax()));

		TaxEngine.Result resultNew = TaxEngine.compute(newRules, new TaxEngine.Input(salary, null, otherIncome, null, inputs.getStcgEquity(), inputs.getLtcgEquity(), inputs.getStcgOther(), inputs.getLtcgOther()));
		TaxEngine.Result resultOld = TaxEngine.compute(oldRules, new TaxEngine.Input(salary, exemptions, otherIncome, chapterVia, inputs.getStcgEquity(), inputs.getLtcgEquity(), inputs.getStcgOther(), inputs.getLtcgOther()));

		BigDecimal tds = nz(inputs.getTdsSalary()).add(nz(inputs.getTdsOther()));
		BigDecimal paid = tds.add(nz(inputs.getAdvanceTaxPaid()));
		summary.setTaxPaid(paid);
		summary.setNewRegime(regime(REGIME_NEW, resultNew, paid));
		summary.setOldRegime(regime(REGIME_OLD, resultOld, paid));
		boolean newBetter = resultNew.totalTax().compareTo(resultOld.totalTax()) <= 0;
		summary.setBetterRegime(newBetter ? REGIME_NEW : REGIME_OLD);
		BigDecimal liability = (newBetter ? resultNew : resultOld).totalTax().subtract(tds);
		summary.setAdvance(advance(liability, from));
		summary.setInvestments(investments(userId, from, to));
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return summary;
	}

	// Everything the app knows about investments. Gains are not realised until a sale, so nothing here changes the tax; sales are typed in the gain boxes.
	private com.wealth.common.model.dto.tax.TaxInvestmentsDto investments(String userId, LocalDate from, LocalDate to) {
		com.wealth.common.model.dto.tax.TaxInvestmentsDto result = new com.wealth.common.model.dto.tax.TaxInvestmentsDto();
		BigDecimal invested = BigDecimal.ZERO;
		BigDecimal value = BigDecimal.ZERO;
		LocalDate today = LocalDate.now(ZoneId.of(WealthServiceConstants.REWARD_ZONE));
		for (com.wealth.common.model.dto.tax.TaxHoldingDto holding : taxDao.findHoldings(userId)) {
			boolean rupees = WealthServiceConstants.CURRENCY_INR.equals(holding.getCurrency()) && WealthServiceConstants.CURRENCY_INR.equals(holding.getAccountCurrency());
			if (holding.getCurrentValue() != null && holding.getInvestedValue() != null && holding.getCurrency() != null && holding.getCurrency().equals(holding.getAccountCurrency())) {
				holding.setGain(holding.getCurrentValue().subtract(holding.getInvestedValue()));
			}
			holding.setTerm(term(holding, today));
			if (WealthServiceConstants.TAX_TERM_UNKNOWN.equals(holding.getTerm())) {
				result.setUnknownTermCount(result.getUnknownTermCount() + 1);
			}
			if (!rupees) {
				result.setForeignCount(result.getForeignCount() + 1);
			} else if (holding.getCurrentValue() == null) {
				result.setUnpricedCount(result.getUnpricedCount() + 1);
			} else if (holding.getInvestedValue() != null) {
				invested = invested.add(holding.getInvestedValue());
				value = value.add(holding.getCurrentValue());
			}
			result.getHoldings().add(holding);
		}
		result.setInvested(invested);
		result.setCurrentValue(value);
		result.setGain(value.subtract(invested));
		result.setClosed(taxDao.findClosedHoldings(userId, from, to));
		for (TaxIncomeLineDto flow : taxDao.findInvestmentFlows(userId, from, to)) {
			flow.setCounted(false);
			result.getFlows().add(flow);
		}
		return result;
	}

	// Only two classes have a rule here: listed Indian shares (12 months) and foreign shares (24 months); every other class stays unknown rather than guessed.
	private static String term(com.wealth.common.model.dto.tax.TaxHoldingDto holding, LocalDate today) {
		int months = WealthServiceConstants.TAX_CLASS_INDIAN_EQUITY.equals(holding.getAssetClass()) ? WealthServiceConstants.TAX_EQUITY_LONG_MONTHS
				: WealthServiceConstants.TAX_CLASS_US_EQUITY.equals(holding.getAssetClass()) ? WealthServiceConstants.TAX_FOREIGN_LONG_MONTHS : 0;
		if (holding.getBoughtOn() == null || months == 0) {
			return WealthServiceConstants.TAX_TERM_UNKNOWN;
		}
		LocalDate longFrom = LocalDate.parse(holding.getBoughtOn()).plusMonths(months);
		holding.setLongTermFrom(longFrom.toString());
		return longFrom.isAfter(today) ? WealthServiceConstants.TAX_TERM_SHORT : WealthServiceConstants.TAX_TERM_LONG;
	}

	private static List<TaxAdvanceDto> advance(BigDecimal liability, LocalDate from) {
		List<TaxAdvanceDto> dates = new ArrayList<>();
		if (liability.compareTo(WealthServiceConstants.TAX_ADVANCE_MIN) < 0) {
			return dates;
		}
		LocalDate today = LocalDate.now(ZoneId.of(WealthServiceConstants.REWARD_ZONE));
		for (int i = 0; i < WealthServiceConstants.TAX_ADVANCE_PERCENT.length; i++) {
			int month = WealthServiceConstants.TAX_ADVANCE_MONTHS[i];
			LocalDate due = LocalDate.of(month == 3 ? from.getYear() + 1 : from.getYear(), month, 15);
			TaxAdvanceDto dto = new TaxAdvanceDto();
			dto.setDueOn(due.toString());
			dto.setPercent(WealthServiceConstants.TAX_ADVANCE_PERCENT[i]);
			dto.setAmount(liability.multiply(BigDecimal.valueOf(dto.getPercent())).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP));
			dto.setPassed(due.isBefore(today));
			dates.add(dto);
		}
		return dates;
	}

	private static TaxRegimeDto regime(String name, TaxEngine.Result r, BigDecimal paid) {
		TaxRegimeDto dto = new TaxRegimeDto();
		dto.setRegime(name);
		dto.setGrossIncome(r.grossIncome());
		dto.setStandardDeduction(r.standardDeduction());
		dto.setExemptions(r.exemptions());
		dto.setDeductions(r.deductions());
		dto.setTaxableIncome(r.taxableIncome());
		dto.setSlabTax(r.slabTax());
		dto.setRebate(r.rebate());
		dto.setGainsTax(r.gainsTax());
		dto.setSurcharge(r.surcharge());
		dto.setCess(r.cess());
		dto.setTotalTax(r.totalTax());
		dto.setPayable(r.totalTax().subtract(paid));
		return dto;
	}

	private static TaxIncomeLineDto line(String key, String label, String note, BigDecimal amount, int count, boolean counted) {
		TaxIncomeLineDto dto = new TaxIncomeLineDto();
		dto.setKey(key);
		dto.setLabel(label);
		dto.setNote(note);
		dto.setAmount(amount);
		dto.setCount(count);
		dto.setCounted(counted);
		return dto;
	}

	private static BigDecimal nz(BigDecimal value) {
		return value == null ? BigDecimal.ZERO : value;
	}

	private static BigDecimal cap(BigDecimal value, BigDecimal max) {
		return nz(value).min(max);
	}

	private static TaxEngine.Rules parse(String json) {
		try {
			JsonNode node = JSON.readTree(json);
			List<TaxEngine.Slab> slabs = new ArrayList<>();
			for (JsonNode slab : node.get("slabs")) {
				slabs.add(new TaxEngine.Slab(slab.get(0).isNull() ? null : slab.get(0).decimalValue(), slab.get(1).decimalValue()));
			}
			List<TaxEngine.Surcharge> surcharge = new ArrayList<>();
			for (JsonNode step : node.get("surcharge")) {
				surcharge.add(new TaxEngine.Surcharge(step.get(0).decimalValue(), step.get(1).decimalValue()));
			}
			return new TaxEngine.Rules(slabs, node.get("standardDeduction").decimalValue(), node.get("rebateLimit").decimalValue(), node.get("rebateMax").decimalValue(), node.get("marginalRelief").asBoolean(),
					node.get("cessPercent").decimalValue(), surcharge, node.get("stcgEquity").decimalValue(), node.get("ltcgEquity").decimalValue(), node.get("ltcgEquityExempt").decimalValue(),
					node.get("ltcgOther").decimalValue());
		} catch (Exception e) {
			LOGGER.error("The tax rules could not be read: " + e.getClass().getSimpleName());
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}
}

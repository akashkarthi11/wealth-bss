package com.wealth.bss.daoimplement;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthTaxDao;
import com.wealth.bss.common.model.entity.WealthTaxRuleEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.TaxQueryConstants;
import com.wealth.common.model.dto.tax.TaxIncomeLineDto;
import com.wealth.common.model.dto.tax.TaxInputsDto;

@Repository
public class WealthTaxDaoImple extends WealthBaseDaoImple implements IfWealthTaxDao {

	public WealthTaxDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<TaxIncomeLineDto> findIncomeByCategory(String userId, LocalDate from, LocalDate to) {
		return jdbcTemplate.query(TaxQueryConstants.FIND_INCOME_BY_CATEGORY, new BeanPropertyRowMapper<>(TaxIncomeLineDto.class), userId, Date.valueOf(from), Date.valueOf(to));
	}

	@Override
	public TaxIncomeLineDto findBondInterest(String userId, LocalDate from, LocalDate to) {
		return jdbcTemplate.queryForObject(TaxQueryConstants.FIND_BOND_INTEREST, new BeanPropertyRowMapper<>(TaxIncomeLineDto.class), userId, Date.valueOf(from), Date.valueOf(to));
	}

	@Override
	public TaxInputsDto findInputs(String userId, int taxYear) {
		List<TaxInputsDto> rows = jdbcTemplate.query(TaxQueryConstants.FIND_INPUTS, new BeanPropertyRowMapper<>(TaxInputsDto.class), userId, taxYear);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	@Transactional
	public void saveInputs(String userId, TaxInputsDto i) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		jdbcTemplate.update(TaxQueryConstants.SAVE_INPUTS, userId, i.getTaxYear(), i.getGrossSalary(), i.getTdsSalary(), i.getProfessionalTax(), i.getHraExemption(), i.getTdsOther(),
				i.getAdvanceTaxPaid(), i.getDeduction80c(), i.getDeduction80d(), i.getDeduction80ccd1b(), i.getHomeLoanInterest(), i.getDeductionOther(), i.getStcgEquity(), i.getLtcgEquity(),
				i.getStcgOther(), i.getLtcgOther());
	}

	@Override
	public List<WealthTaxRuleEntity> findRules(int taxYear) {
		return jdbcTemplate.query(TaxQueryConstants.FIND_RULES, new BeanPropertyRowMapper<>(WealthTaxRuleEntity.class), taxYear);
	}

	@Override
	public List<com.wealth.common.model.dto.tax.TaxHoldingDto> findHoldings(String userId) {
		return jdbcTemplate.query(TaxQueryConstants.FIND_HOLDINGS, new BeanPropertyRowMapper<>(com.wealth.common.model.dto.tax.TaxHoldingDto.class), userId);
	}

	@Override
	public List<com.wealth.common.model.dto.tax.TaxHoldingDto> findClosedHoldings(String userId, LocalDate from, LocalDate to) {
		return jdbcTemplate.query(TaxQueryConstants.FIND_CLOSED_HOLDINGS, new BeanPropertyRowMapper<>(com.wealth.common.model.dto.tax.TaxHoldingDto.class), userId, Date.valueOf(from), Date.valueOf(to));
	}

	@Override
	public List<TaxIncomeLineDto> findInvestmentFlows(String userId, LocalDate from, LocalDate to) {
		return jdbcTemplate.query(TaxQueryConstants.FIND_INVESTMENT_FLOWS, new BeanPropertyRowMapper<>(TaxIncomeLineDto.class), userId, Date.valueOf(from), Date.valueOf(to));
	}

	@Override
	@Transactional
	public boolean saveBoughtOn(String userId, String accountId, String instrumentId, LocalDate boughtOn) {
		setActor(WealthServiceConstants.ACTOR_OWNER);
		return jdbcTemplate.update(TaxQueryConstants.SAVE_BOUGHT_ON, boughtOn == null ? null : Date.valueOf(boughtOn), userId, accountId, instrumentId) > 0;
	}
}

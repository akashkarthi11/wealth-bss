package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthBondDao;
import com.wealth.bss.common.model.entity.WealthBondHoldingEntity;
import com.wealth.bss.common.model.entity.WealthBondPartEntity;
import com.wealth.bss.common.model.entity.WealthBondPayoutEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.BondQueryConstants;
import com.wealth.common.logger.KarthiLogger;

@Repository
public class WealthBondDaoImple extends WealthBaseDaoImple implements IfWealthBondDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthBondDaoImple.class);

	public WealthBondDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthBondHoldingEntity> findBondsByUser(String userId) {
		String methodName = "findBondsByUser";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthBondHoldingEntity> rows = jdbcTemplate.query(BondQueryConstants.FIND_BONDS_BY_USER, new BeanPropertyRowMapper<>(WealthBondHoldingEntity.class), userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	public List<WealthBondPayoutEntity> findPayoutsByUser(String userId) {
		String methodName = "findPayoutsByUser";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthBondPayoutEntity> rows = jdbcTemplate.query(BondQueryConstants.FIND_BOND_PAYOUTS_BY_USER, new BeanPropertyRowMapper<>(WealthBondPayoutEntity.class), userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	public List<WealthBondPartEntity> findPartsByUser(String userId) {
		String methodName = "findPartsByUser";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthBondPartEntity> rows = jdbcTemplate.query(BondQueryConstants.FIND_BOND_PARTS_BY_USER, new BeanPropertyRowMapper<>(WealthBondPartEntity.class), userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	@Transactional
	public void saveBond(String actor, WealthBondHoldingEntity bond, List<WealthBondPayoutEntity> payouts) {
		String methodName = "saveBond";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(actor);
		if (bond.getIsin() != null && !bond.getIsin().isEmpty()) {
			jdbcTemplate.update(BondQueryConstants.UPDATE_BOND_ISIN, bond.getIsin(), bond.getInstrumentId(), bond.getIsin());
		}
		jdbcTemplate.update(BondQueryConstants.UPDATE_HOLDING_BOUGHT_ON, bond.getBoughtOn(), bond.getAccountId(), bond.getInstrumentId());
		jdbcTemplate.update(BondQueryConstants.UPSERT_BOND_TERMS, bond.getInstrumentId(), bond.getIssuer(), bond.getFaceValue(), bond.getCouponRate(), bond.getCouponType(),
				bond.getPayoutFrequency(), bond.getDayCount(), bond.getIssueDate(), bond.getMaturityDate(), bond.getRepayment(), bond.getSecured(), bond.getSeniority(), bond.getRating(),
				bond.getRatingAgency(), bond.getSourceUrls(), bond.getPayoutDay());
		jdbcTemplate.update(BondQueryConstants.DELETE_BOND_PARTS, bond.getInstrumentId());
		for (WealthBondPartEntity part : bond.getParts()) {
			jdbcTemplate.update(BondQueryConstants.INSERT_BOND_PART, bond.getInstrumentId(), part.getDueOn(), part.getPercent());
		}
		jdbcTemplate.update(BondQueryConstants.DELETE_EXPECTED_BOND_PAYOUTS, bond.getAccountId(), bond.getInstrumentId());
		for (WealthBondPayoutEntity payout : payouts) {
			jdbcTemplate.update(BondQueryConstants.INSERT_BOND_PAYOUT, bond.getAccountId(), bond.getInstrumentId(), payout.getDueOn(), payout.getKind(), payout.getExpectedAmount());
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | payouts=" + payouts.size());
	}
}

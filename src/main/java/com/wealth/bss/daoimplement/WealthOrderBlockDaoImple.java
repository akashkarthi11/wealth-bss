package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthOrderBlockDao;
import com.wealth.bss.common.model.entity.WealthOrderBlockScanEntity;
import com.wealth.bss.query.OrderBlockQueryConstants;

@Repository
public class WealthOrderBlockDaoImple extends WealthBaseDaoImple implements IfWealthOrderBlockDao {

	public WealthOrderBlockDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	@Transactional
	public void upsert(WealthOrderBlockScanEntity scan) {
		setActor(scan);
		jdbcTemplate.update(OrderBlockQueryConstants.UPSERT_SCAN, scan.getSymbol(), scan.getName(), scan.getIndustry(), scan.getLastPrice(), scan.getChangePct(), scan.getBiasDay(), scan.getBias15m(),
				scan.getLabel(), scan.getScore(), scan.getZoneType(), scan.getZoneState(), scan.getZoneLow(), scan.getZoneHigh(), scan.getZoneDistancePct(), scan.getSupportLow(), scan.getSupportHigh(),
				scan.getResistanceLow(), scan.getResistanceHigh(), scan.getAtrPct(), scan.getWeekBias(), scan.getWeekSupportLow(), scan.getWeekSupportHigh(), scan.getWeekSupportState(), scan.getWeekSupportDistancePct(),
				scan.getWeekResistanceLow(), scan.getWeekResistanceHigh(), scan.getWeekResistanceState(), scan.getWeekResistanceDistancePct());
	}

	@Override
	public List<WealthOrderBlockScanEntity> findAll() {
		return jdbcTemplate.query(OrderBlockQueryConstants.FIND_ALL, new BeanPropertyRowMapper<>(WealthOrderBlockScanEntity.class));
	}

	@Override
	@Transactional
	public void saveVerdict(String symbol, String verdict, int confidence, String rationale, String detail, String model, String day) {
		jdbcTemplate.update(OrderBlockQueryConstants.UPDATE_VERDICT, verdict, confidence, rationale, detail, model, day, symbol);
	}

	@Override
	public long count() {
		Long count = jdbcTemplate.queryForObject(OrderBlockQueryConstants.COUNT, Long.class);
		return count == null ? 0 : count;
	}
}

package com.wealth.bss.daoimplement;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthOrderBlockDao;
import com.wealth.bss.common.model.entity.WealthOrderBlockScanEntity;
import com.wealth.bss.config.AngelOneClient.Bar;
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
				scan.getWeekResistanceLow(), scan.getWeekResistanceHigh(), scan.getWeekResistanceState(), scan.getWeekResistanceDistancePct(), scan.getSignal());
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
	@Transactional
	public void recordCheck(String symbol, String day, String bias, String verdict, int confidence, String group, String business, String fit, BigDecimal basePrice, BigDecimal zoneLow, BigDecimal zoneHigh) {
		jdbcTemplate.update(OrderBlockQueryConstants.UPSERT_OUTCOME, symbol, day, bias, verdict, confidence, group, business, fit, basePrice, zoneLow, zoneHigh);
	}

	@Override
	public List<OpenCheck> findOpenChecks() {
		return jdbcTemplate.query(OrderBlockQueryConstants.FIND_OPEN_OUTCOMES,
				(rs, row) -> new OpenCheck(rs.getString("ID"), rs.getString("SYMBOL"), rs.getString("CHECKED_ON"), rs.getString("BIAS"), rs.getBigDecimal("BASE_PRICE"), rs.getInt("HORIZON_DAYS")));
	}

	@Override
	@Transactional
	public void resolveCheck(String id, String day, BigDecimal endPrice, BigDecimal returnPct, BigDecimal bestPct, BigDecimal worstPct, boolean worked) {
		jdbcTemplate.update(OrderBlockQueryConstants.RESOLVE_OUTCOME, day, endPrice, returnPct, bestPct, worstPct, worked, id);
	}

	@Override
	@Transactional
	public int saveCandles(String symbol, String timeframe, String source, List<Bar> bars) {
		// one candle per start: the statement cannot write the same row twice. A candle without a time or a price above zero is left out, so it never refuses the rest.
		Map<String, Bar> byTime = new LinkedHashMap<>();
		bars.stream().filter(bar -> bar.time() != null && bar.time().length() >= 19 && priced(bar.open()) && priced(bar.high()) && priced(bar.low()) && priced(bar.close())).forEach(bar -> byTime.put(bar.time(), bar));
		if (byTime.isEmpty()) {
			return 0;
		}
		StringBuilder json = new StringBuilder("[");
		for (Bar bar : byTime.values()) {
			json.append(json.length() > 1 ? "," : "").append("{\"t\":\"").append(bar.time().replace("\\", "").replace("\"", "")).append("\",\"o\":").append(bar.open().toPlainString()).append(",\"h\":")
					.append(bar.high().toPlainString()).append(",\"l\":").append(bar.low().toPlainString()).append(",\"c\":").append(bar.close().toPlainString()).append(",\"v\":").append(Math.max(0, bar.volume())).append('}');
		}
		return jdbcTemplate.update(OrderBlockQueryConstants.UPSERT_CANDLES, symbol, timeframe, source, json.append(']').toString());
	}

	private static boolean priced(BigDecimal price) {
		return price != null && price.signum() > 0;
	}

	@Override
	public List<Bar> findCandles(String symbol, String timeframe, String from) {
		return jdbcTemplate.query(OrderBlockQueryConstants.FIND_CANDLES, (rs, row) -> new Bar(rs.getString("BAR_TIME"), rs.getBigDecimal("OPEN_PRICE"), rs.getBigDecimal("HIGH_PRICE"), rs.getBigDecimal("LOW_PRICE"),
				rs.getBigDecimal("CLOSE_PRICE"), rs.getLong("VOLUME")), symbol, timeframe, from);
	}

	@Override
	@Transactional
	public void deleteCandles(String symbol, String timeframe) {
		jdbcTemplate.update(OrderBlockQueryConstants.DELETE_CANDLES, symbol, timeframe);
	}

	@Override
	@Transactional
	public int pruneCandles(String timeframe, String before) {
		return jdbcTemplate.update(OrderBlockQueryConstants.PRUNE_CANDLES, timeframe, before);
	}

	@Override
	public long count() {
		Long count = jdbcTemplate.queryForObject(OrderBlockQueryConstants.COUNT, Long.class);
		return count == null ? 0 : count;
	}
}

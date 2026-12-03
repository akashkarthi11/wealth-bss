package com.wealth.bss.serviceimplement;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthStockListDao;
import com.wealth.bss.config.ScripMasterClient;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfStockListService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.invest.StockDto;
import com.wealth.common.model.dto.invest.StockListDto;
import com.wealth.common.model.dto.invest.StockSearchRequestDto;

@Service
public class StockListServiceImple implements IfStockListService {

	private static final KarthiLogger LOGGER = new KarthiLogger(StockListServiceImple.class);
	private static final long HOUR_MILLIS = 3_600_000L;

	private final IfWealthStockListDao dao;
	private final ScripMasterClient client;
	private final Clock clock;
	// When the due check last ran, so the table is asked at most once an hour.
	private final AtomicLong lastCheck = new AtomicLong(0L);

	@Autowired
	public StockListServiceImple(IfWealthStockListDao dao, ScripMasterClient client) {
		this(dao, client, Clock.system(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
	}

	StockListServiceImple(IfWealthStockListDao dao, ScripMasterClient client, Clock clock) {
		this.dao = dao;
		this.client = client;
		this.clock = clock;
	}

	@Override
	public StockListDto search(StockSearchRequestDto request) throws KarthiException {
		String query = request == null || request.getQuery() == null ? "" : request.getQuery().trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9 &.-]", "").replaceAll("\\s+", " ");
		if (query.length() > WealthServiceConstants.STOCK_QUERY_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String exchange = request == null || request.getExchange() == null ? "" : request.getExchange().trim().toUpperCase(Locale.ROOT);
		if (!exchange.isEmpty() && !"NSE".equals(exchange) && !"BSE".equals(exchange)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		StockListDto result = new StockListDto();
		result.setStocks(dao.search(exchange, query + "%", "% " + query + "%", query, WealthServiceConstants.STOCK_SEARCH_LIMIT));
		result.setTotal(dao.count());
		Timestamp refreshed = dao.latestRefresh();
		result.setRefreshedAt(refreshed == null ? "" : refreshed.toInstant().toString());
		return result;
	}

	@Override
	public boolean refresh() {
		try {
			List<StockDto> stocks = client.download(WealthServiceConstants.STOCK_LIST_URL);
			if (stocks.size() < WealthServiceConstants.STOCK_MIN_LISTED) {
				LOGGER.warn("The stock list was not replaced: only " + stocks.size() + " shares were found");
				return false;
			}
			int saved = dao.replaceAll(stocks, Timestamp.from(Instant.ofEpochMilli(clock.millis())));
			LOGGER.info("The stock list was refreshed: " + saved + " shares");
			return true;
		} catch (RuntimeException e) {
			LOGGER.warn("The stock list was not refreshed: " + e.getClass().getSimpleName());
			return false;
		}
	}

	@Override
	public List<BooleanSupplier> dueTasks() {
		long now = clock.millis();
		long before = lastCheck.get();
		if (now - before < WealthServiceConstants.STOCK_RETRY_MINUTES * 60_000L || !lastCheck.compareAndSet(before, now)) {
			return List.of();
		}
		try {
			Timestamp latest = dao.latestRefresh();
			if (latest != null && now - latest.getTime() < WealthServiceConstants.STOCK_REFRESH_HOURS * HOUR_MILLIS) {
				return List.of();
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The stock list age could not be read: " + e.getClass().getSimpleName());
			return List.of();
		}
		return List.of(this::refresh);
	}
}

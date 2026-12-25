package com.wealth.bss.serviceimplement;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfBrokerAllService;
import com.wealth.bss.serviceinterface.IfBrokerHoldingsService;
import com.wealth.bss.serviceinterface.IfInvestmentsService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.admin.BrokerFetchAllDto;
import com.wealth.common.model.dto.admin.BrokerFetchRowDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class BrokerAllServiceImple implements IfBrokerAllService {

	private static final KarthiLogger LOGGER = new KarthiLogger(BrokerAllServiceImple.class);
	private static final String FAILED = "Failed";
	private static final int WORKERS = 8;

	private final List<IfBrokerHoldingsService> brokers;
	private final IfInvestmentsService investmentsService;
	private final long waitMillis;
	private final ExecutorService workers = Executors.newFixedThreadPool(WORKERS, runnable -> {
		Thread thread = new Thread(runnable, "broker-fetch-all");
		thread.setDaemon(true);
		return thread;
	});

	@Autowired
	public BrokerAllServiceImple(List<IfBrokerHoldingsService> brokers, IfInvestmentsService investmentsService) {
		this(brokers, investmentsService, WealthServiceConstants.BROKER_FETCH_ALL_WAIT_MILLIS);
	}

	BrokerAllServiceImple(List<IfBrokerHoldingsService> brokers, IfInvestmentsService investmentsService, long waitMillis) {
		this.brokers = brokers;
		this.investmentsService = investmentsService;
		this.waitMillis = waitMillis;
	}

	@Override
	public BrokerFetchAllDto fetchAll() {
		String methodName = "fetchAll";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		if (userId == null || userId.isBlank()) {
			throw new KarthiException(BaseError.PROVIDER_INVALID);
		}
		List<Future<BrokerFetchRowDto>> asked = new ArrayList<>();
		for (IfBrokerHoldingsService broker : brokers) {
			asked.add(workers.submit(() -> as(userId, broker)));
		}
		long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMillis);
		List<BrokerFetchRowDto> rows = new ArrayList<>();
		for (int i = 0; i < asked.size(); i++) {
			rows.add(answer(brokers.get(i).brokerProvider(), asked.get(i), Math.max(0, end - System.nanoTime())));
		}
		BrokerFetchAllDto result = new BrokerFetchAllDto();
		result.setBrokers(rows);
		result.setInvestments(investmentsService.list());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return result;
	}

	// The caller's id is set on the worker thread for the time of the fetch only.
	private static BrokerFetchRowDto as(String userId, IfBrokerHoldingsService broker) {
		RequestHeaderUtil.setUserId(userId);
		try {
			return fetch(broker);
		} finally {
			RequestHeaderUtil.clear();
		}
	}

	private static BrokerFetchRowDto fetch(IfBrokerHoldingsService broker) {
		if (!broker.brokerConnected()) {
			return row(broker.brokerProvider(), WealthServiceConstants.BROKER_NOT_CONNECTED, null);
		}
		try {
			broker.fetchHoldings();
			String note = broker.brokerNote();
			return row(broker.brokerProvider(), failed(note) ? WealthServiceConstants.BROKER_FAILED : WealthServiceConstants.BROKER_DONE, note);
		} catch (KarthiException e) {
			String note = broker.brokerNote();
			return row(broker.brokerProvider(), BaseError.BROKER_SIGN_IN_NEEDED.equals(e.getMessage()) ? WealthServiceConstants.BROKER_SIGN_IN : WealthServiceConstants.BROKER_FAILED,
					failed(note) ? note : null);
		}
	}

	// A broker that is still busy at the end of the wait goes on in the background and shows at the next read.
	private static BrokerFetchRowDto answer(String provider, Future<BrokerFetchRowDto> asked, long nanos) {
		try {
			return asked.get(nanos, TimeUnit.NANOSECONDS);
		} catch (TimeoutException e) {
			return row(provider, WealthServiceConstants.BROKER_RUNNING, null);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return row(provider, WealthServiceConstants.BROKER_RUNNING, null);
		} catch (ExecutionException e) {
			LOGGER.warn("Fetch of " + provider + " failed: " + e.getCause().getClass().getSimpleName());
			return row(provider, WealthServiceConstants.BROKER_FAILED, null);
		}
	}

	private static boolean failed(String note) {
		return note != null && note.startsWith(FAILED);
	}

	private static BrokerFetchRowDto row(String provider, String state, String note) {
		BrokerFetchRowDto row = new BrokerFetchRowDto();
		row.setProvider(provider);
		row.setState(state);
		row.setNote(note);
		return row;
	}
}

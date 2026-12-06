package com.wealth.bss.serviceimplement;

import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthNetWorthDao;
import com.wealth.bss.common.model.entity.WealthNetWorthSnapshotEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfAccountsService;
import com.wealth.bss.serviceinterface.IfNetWorthService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.account.AccountTotalsDto;
import com.wealth.common.model.dto.account.AccountsOverviewDto;
import com.wealth.common.model.dto.account.NetWorthHistoryDto;
import com.wealth.common.model.dto.account.NetWorthHistoryRequestDto;
import com.wealth.common.model.dto.account.NetWorthPointDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class NetWorthServiceImple implements IfNetWorthService {

	private static final KarthiLogger LOGGER = new KarthiLogger(NetWorthServiceImple.class);

	private final IfWealthNetWorthDao netWorthDao;
	private final IfAccountsService accountsService;

	public NetWorthServiceImple(IfWealthNetWorthDao netWorthDao, IfAccountsService accountsService) {
		this.netWorthDao = netWorthDao;
		this.accountsService = accountsService;
	}

	@Override
	public NetWorthHistoryDto history(NetWorthHistoryRequestDto request) {
		String methodName = "history";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		LocalDate today = LocalDate.now(ZoneId.of(WealthServiceConstants.BROKER_ZONE));
		LocalDate from = fromOf(request == null ? null : request.getRange(), today);
		NetWorthHistoryDto result = new NetWorthHistoryDto();
		for (WealthNetWorthSnapshotEntity row : netWorthDao.findByUser(RequestHeaderUtil.getUserId(), from == null ? null : Date.valueOf(from))) {
			NetWorthPointDto point = new NetWorthPointDto();
			point.setDate(row.getSnapDate().toString());
			point.setCasa(row.getCasa());
			point.setInvestment(row.getInvestment());
			point.setLiability(row.getLiability());
			point.setNetWorth(row.getNetWorth());
			point.setSource(row.getSource());
			result.getPoints().add(point);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | points=" + result.getPoints().size());
		return result;
	}

	private static LocalDate fromOf(String range, LocalDate today) {
		if ("1M".equals(range)) {
			return today.minusMonths(1);
		}
		if ("3M".equals(range)) {
			return today.minusMonths(3);
		}
		if ("6M".equals(range)) {
			return today.minusMonths(6);
		}
		if ("1Y".equals(range)) {
			return today.minusYears(1);
		}
		if ("ALL".equals(range)) {
			return null;
		}
		throw new KarthiException(BaseError.INVALID_REQUEST);
	}

	@Override
	public int snapshotAll() {
		String methodName = "snapshotAll";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		Date today = Date.valueOf(LocalDate.now(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
		int saved = 0;
		List<String> users = netWorthDao.findUserIds();
		for (String userId : users) {
			try {
				AccountsOverviewDto overview = accountsService.overviewOf(userId);
				AccountTotalsDto totals = overview.getTotals();
				WealthNetWorthSnapshotEntity row = new WealthNetWorthSnapshotEntity();
				row.setUserId(userId);
				row.setSnapDate(today);
				row.setCasa(totals.getCasa());
				row.setInvestment(totals.getInvestment());
				row.setLiability(totals.getLiability());
				row.setNetWorth(totals.getNetWorth());
				row.setAccountsCounted(overview.getBanks().stream().mapToInt(bank -> bank.getAccounts().size()).sum() + overview.getInvestmentAccounts().size());
				netWorthDao.upsert(row);
				saved++;
			} catch (RuntimeException e) {
				LOGGER.warn("The net worth snapshot failed for one user (" + e.getClass().getSimpleName() + ")");
			}
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | users=" + users.size() + " saved=" + saved);
		return saved;
	}
}

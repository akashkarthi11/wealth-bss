package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthRewardDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRewardsService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.reward.RewardLineDto;
import com.wealth.common.model.dto.reward.RewardsViewDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class RewardsServiceImple implements IfRewardsService {

	private static final KarthiLogger LOGGER = new KarthiLogger(RewardsServiceImple.class);

	private final IfWealthRewardDao rewardDao;

	public RewardsServiceImple(IfWealthRewardDao rewardDao) {
		this.rewardDao = rewardDao;
	}

	@Override
	public RewardsViewDto view() {
		String methodName = "view";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		RewardsViewDto view = new RewardsViewDto();
		view.setAccounts(merge(rewardDao.findCreditByAccount(userId), rewardDao.findExpectedByAccount(userId), false));
		view.setMonths(merge(rewardDao.findCreditByMonth(userId), rewardDao.findExpectedByMonth(userId), true));
		view.setCredited(sum(view.getAccounts(), true));
		view.setExpected(sum(view.getAccounts(), false));
		String month = LocalDate.now(ZoneId.of(WealthServiceConstants.REWARD_ZONE)).toString().substring(0, 7);
		view.setCreditedMonth(monthOf(view.getMonths(), month, true));
		view.setExpectedMonth(monthOf(view.getMonths(), month, false));
		view.setExpectedPoints(rewardDao.findExpectedPoints(userId));
		view.setCreditedItems(rewardDao.findCredits(userId));
		view.setExpectedItems(rewardDao.findExpectedItems(userId));
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return view;
	}

	// One row per label with both amounts: credited first, then the labels that only have expected earnings. Months come newest first.
	private static List<RewardLineDto> merge(List<RewardLineDto> credited, List<RewardLineDto> expected, boolean newestFirst) {
		Map<String, RewardLineDto> rows = new LinkedHashMap<>();
		for (RewardLineDto line : credited) {
			line.setExpected(BigDecimal.ZERO);
			rows.put(line.getLabel(), line);
		}
		for (RewardLineDto line : expected) {
			RewardLineDto row = rows.get(line.getLabel());
			if (row == null) {
				row = new RewardLineDto();
				row.setLabel(line.getLabel());
				row.setCredited(BigDecimal.ZERO);
				rows.put(line.getLabel(), row);
			}
			row.setExpected(line.getExpected());
			row.setCount(row.getCount() + line.getCount());
		}
		List<RewardLineDto> list = new ArrayList<>(rows.values());
		if (newestFirst) {
			list.sort((a, b) -> b.getLabel().compareTo(a.getLabel()));
		}
		return list;
	}

	private static BigDecimal sum(List<RewardLineDto> lines, boolean credited) {
		BigDecimal total = BigDecimal.ZERO;
		for (RewardLineDto line : lines) {
			total = total.add(credited ? line.getCredited() : line.getExpected());
		}
		return total;
	}

	private static BigDecimal monthOf(List<RewardLineDto> months, String month, boolean credited) {
		for (RewardLineDto line : months) {
			if (month.equals(line.getLabel())) {
				return credited ? line.getCredited() : line.getExpected();
			}
		}
		return BigDecimal.ZERO;
	}
}

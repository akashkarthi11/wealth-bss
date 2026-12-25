package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthRewardDao;
import com.fasterxml.jackson.core.type.TypeReference;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfRewardsService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.reward.OfferDto;
import com.wealth.common.model.dto.reward.OffersDto;
import com.wealth.common.model.dto.reward.RewardLineDto;
import com.wealth.common.model.dto.reward.RewardsViewDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class RewardsServiceImple implements IfRewardsService {

	private static final KarthiLogger LOGGER = new KarthiLogger(RewardsServiceImple.class);

	// The most uses a limit can name (a 4-byte column holds more; nobody needs it).
	private static final int MAX_COUNT = 100000;

	private final IfWealthRewardDao rewardDao;

	private final IfNexusReadService nexusReadService;

	public RewardsServiceImple(IfWealthRewardDao rewardDao, IfNexusReadService nexusReadService) {
		this.rewardDao = rewardDao;
		this.nexusReadService = nexusReadService;
	}

	@Override
	public RewardsViewDto view() {
		// One copy a month per user: the screen runs 9 aggregate queries, so it is kept briefly and dropped when its inputs change.
		String month = LocalDate.now(ZoneId.of(WealthServiceConstants.REWARD_ZONE)).toString().substring(0, 7);
		return nexusReadService.remember(WealthServiceConstants.NEXUS_READ_REWARDS, month, Duration.ofSeconds(WealthServiceConstants.NEXUS_MEMO_REWARDS_SECONDS),
				new TypeReference<RewardsViewDto>() {
				}, this::buildView);
	}

	private RewardsViewDto buildView() {
		String methodName = "view";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		linkArrivedCashback(userId);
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

	// Each arrived cashback closes one expected cashback, so the same money is not shown twice. A failure here never hides the screen.
	private void linkArrivedCashback(String userId) {
		try {
			Set<String> used = new HashSet<>();
			for (Map.Entry<String, String> match : rewardDao.findCashbackMatches(userId, WealthServiceConstants.REWARD_LINK_DAYS)) {
				if (!used.contains(match.getKey()) && !used.contains(match.getValue()) && rewardDao.linkCashback(userId, match.getKey(), match.getValue())) {
					used.add(match.getKey());
					used.add(match.getValue());
				}
			}
			LOGGER.info("cashback linked=" + used.size() / 2);
		} catch (DataAccessException e) {
			LOGGER.warn("Arrived cashback was not linked (" + e.getClass().getSimpleName() + ")");
		}
	}

	@Override
	public OffersDto offers() {
		OffersDto result = new OffersDto();
		result.setOffers(rewardDao.findOffers(RequestHeaderUtil.getUserId()));
		return result;
	}

	@Override
	public OffersDto saveOffer(OfferDto request) {
		String methodName = "saveOffer";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		OfferDto offer = checked(request);
		boolean saved = offer.getId() == null ? rewardDao.insertOffer(userId, offer) : rewardDao.updateOffer(userId, offer);
		if (!saved) {
			throw new KarthiException(offer.getId() == null ? BaseError.WEALTH_ACCOUNT_NOT_FOUND : BaseError.INVALID_REQUEST);
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_REWARDS, userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return offers();
	}

	@Override
	public OffersDto deleteOffer(IdRequestDto request) {
		if (request == null || !isId(request.getId()) || !rewardDao.deleteOffer(RequestHeaderUtil.getUserId(), request.getId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_REWARDS, RequestHeaderUtil.getUserId());
		return offers();
	}

	// A clean copy of the request: values trimmed and in range, fields that do not apply to the chosen kind cleared. Anything else is refused.
	private static OfferDto checked(OfferDto in) {
		if (in == null || !isId(in.getAccountId()) || (in.getId() != null && !isId(in.getId()))) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		OfferDto out = new OfferDto();
		out.setId(in.getId());
		out.setAccountId(in.getAccountId());
		out.setTitle(text(in.getTitle(), WealthServiceConstants.OFFER_TITLE_MAX, true));
		out.setMerchants(merchants(in.getMerchants()));
		out.setPaymentMode(oneOf(in.getPaymentMode(), "any", "upi", "card"));
		out.setWeekdays(weekdays(in.getWeekdays()));
		out.setBenefitType(oneOf(in.getBenefitType(), "percent", "flat", "per_block"));
		out.setBenefitValue(amount(in.getBenefitValue(), true));
		if ("percent".equals(out.getBenefitType()) && out.getBenefitValue().compareTo(BigDecimal.valueOf(100)) > 0) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		out.setBlockAmount("per_block".equals(out.getBenefitType()) ? amount(in.getBlockAmount(), true) : null);
		out.setMaxBenefit(amount(in.getMaxBenefit(), false));
		out.setMinSpend(amount(in.getMinSpend(), false));
		out.setMaxSpend(amount(in.getMaxSpend(), false));
		if (out.getMaxSpend() != null && out.getMinSpend() != null && out.getMaxSpend().compareTo(out.getMinSpend()) < 0) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		out.setRewardUnit(oneOf(in.getRewardUnit(), "cashback", "discount", "coupon"));
		out.setFrequency(oneOf(in.getFrequency(), "unlimited", "one_time", "limited"));
		out.setMaxUses("limited".equals(out.getFrequency()) ? count(in.getMaxUses(), true) : null);
		out.setPeriod(oneOf(in.getPeriod(), "none", "day", "week", "month", "cycle", "year"));
		boolean periodic = !"none".equals(out.getPeriod());
		out.setCycleDay("cycle".equals(out.getPeriod()) ? cycleDay(in.getCycleDay()) : null);
		out.setPeriodMaxUses(periodic ? count(in.getPeriodMaxUses(), false) : null);
		out.setPeriodMaxBenefit(periodic ? amount(in.getPeriodMaxBenefit(), false) : null);
		out.setValidFrom(date(in.getValidFrom()));
		out.setValidTo(date(in.getValidTo()));
		if (out.getValidFrom() != null && out.getValidTo() != null && out.getValidFrom().compareTo(out.getValidTo()) > 0) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		out.setActive(in.isActive());
		out.setVerifyStatus(oneOf(in.getVerifyStatus() == null ? "to_verify" : in.getVerifyStatus(), "to_verify", "verified"));
		out.setApplyMode(oneOf(in.getApplyMode() == null ? "auto" : in.getApplyMode(), "auto", "ask"));
		out.setExclusiveGroup(text(in.getExclusiveGroup(), WealthServiceConstants.OFFER_GROUP_MAX, false));
		out.setNotes(text(in.getNotes(), WealthServiceConstants.OFFER_NOTES_MAX, false));
		return out;
	}

	private static boolean isId(String value) {
		if (value == null) {
			return false;
		}
		try {
			return UUID.fromString(value).toString().equalsIgnoreCase(value);
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	// Trimmed text; empty becomes null when it is optional.
	private static String text(String value, int max, boolean required) {
		String trimmed = value == null ? "" : value.trim();
		if ((required && trimmed.isEmpty()) || trimmed.length() > max) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return trimmed.isEmpty() ? null : trimmed;
	}

	private static String oneOf(String value, String... allowed) {
		for (String option : allowed) {
			if (option.equals(value)) {
				return option;
			}
		}
		throw new KarthiException(BaseError.INVALID_REQUEST);
	}

	// Positive money below the column limit, two decimals; empty is allowed only when optional.
	private static BigDecimal amount(BigDecimal value, boolean required) {
		if (value == null) {
			if (required) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
			return null;
		}
		if (value.signum() <= 0 || value.compareTo(WealthServiceConstants.OFFER_AMOUNT_LIMIT) >= 0) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return value.setScale(2, RoundingMode.HALF_UP);
	}

	private static Integer count(Integer value, boolean required) {
		if (value == null && !required) {
			return null;
		}
		if (value == null || value < 1 || value > MAX_COUNT) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return value;
	}

	private static Integer cycleDay(Integer value) {
		if (value == null || value < 1 || value > WealthServiceConstants.OFFER_CYCLE_DAY_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return value;
	}

	private static String date(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(value.trim()).toString();
		} catch (DateTimeParseException e) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}

	// The words an offer looks for in a payment's text: lower case, distinct, joined by commas (a comma cannot be part of a word).
	private static String merchants(String value) {
		Set<String> words = new LinkedHashSet<>();
		if (value != null) {
			for (String word : value.split(",")) {
				String trimmed = word.trim().toLowerCase(Locale.ROOT);
				if (trimmed.length() > WealthServiceConstants.OFFER_WORD_MAX) {
					throw new KarthiException(BaseError.INVALID_REQUEST);
				}
				if (!trimmed.isEmpty()) {
					words.add(trimmed);
				}
			}
		}
		if (words.size() > WealthServiceConstants.OFFER_WORDS_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return String.join(",", words);
	}

	// Days of the week 0 (Sunday) to 6, distinct and sorted; empty means every day.
	private static String weekdays(String value) {
		Set<Integer> days = new TreeSet<>();
		if (value != null && !value.isBlank()) {
			for (String day : value.split(",")) {
				try {
					int number = Integer.parseInt(day.trim());
					if (number < 0 || number > 6) {
						throw new KarthiException(BaseError.INVALID_REQUEST);
					}
					days.add(number);
				} catch (NumberFormatException e) {
					throw new KarthiException(BaseError.INVALID_REQUEST);
				}
			}
		}
		return days.stream().map(String::valueOf).collect(Collectors.joining(","));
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

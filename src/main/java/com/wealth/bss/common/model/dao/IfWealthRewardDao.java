package com.wealth.bss.common.model.dao;

import java.math.BigDecimal;
import java.util.List;

import com.wealth.common.model.dto.reward.OfferDto;
import com.wealth.common.model.dto.reward.RewardItemDto;
import com.wealth.common.model.dto.reward.RewardLineDto;

// Rewards read for one user: cashback and points credited (income transactions) and the expected earnings of offers.
public interface IfWealthRewardDao {

	// Credited cashback per card (label, credited, count), biggest first.
	List<RewardLineDto> findCreditByAccount(String userId);

	// Credited cashback per month (label YYYY-MM, credited, count), latest 12 months, newest first.
	List<RewardLineDto> findCreditByMonth(String userId);

	// The latest credited cashback transactions.
	List<RewardItemDto> findCredits(String userId);

	// Expected cashback per card (label, expected, count), cash rewards only.
	List<RewardLineDto> findExpectedByAccount(String userId);

	// Expected cashback per month (label YYYY-MM, expected, count), cash rewards only.
	List<RewardLineDto> findExpectedByMonth(String userId);

	// Expected points, in units.
	BigDecimal findExpectedPoints(String userId);

	// The latest expected earnings with the payment that earned them.
	List<RewardItemDto> findExpectedItems(String userId);

	// The user's card offers, active ones first.
	List<OfferDto> findOffers(String userId);

	// Adds an offer; false when the paying account is not the user's.
	boolean insertOffer(String userId, OfferDto offer);

	// Changes the user's offer; false when the offer or the paying account is not the user's.
	boolean updateOffer(String userId, OfferDto offer);

	// Deletes the user's offer; false when it is not theirs.
	boolean deleteOffer(String userId, String offerId);
}

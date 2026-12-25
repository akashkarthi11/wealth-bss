package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthRewardDao;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.reward.OfferDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Adding, changing and deleting a card offer: every field is checked and only what applies to the chosen kind is kept.
class RewardsOffersTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String ACCOUNT = "11111111-1111-1111-1111-111111111111";
	private static final String OFFER = "22222222-2222-2222-2222-222222222222";

	private IfWealthRewardDao dao;
	private RewardsServiceImple service;
	private com.wealth.bss.nexus.service.IfNexusReadService nexus;

	@BeforeEach
	void setUp() {
		dao = mock(IfWealthRewardDao.class);
		nexus = mock(com.wealth.bss.nexus.service.IfNexusReadService.class);
		service = new RewardsServiceImple(dao, nexus);
		RequestHeaderUtil.setUserId(USER);
		when(dao.insertOffer(eq(USER), any())).thenReturn(true);
		when(dao.updateOffer(eq(USER), any())).thenReturn(true);
		when(dao.findOffers(USER)).thenReturn(List.of());
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static OfferDto swiggy() {
		OfferDto o = new OfferDto();
		o.setAccountId(ACCOUNT);
		o.setTitle("  5% on Swiggy ");
		o.setMerchants(" Swiggy, INSTAMART ,swiggy,");
		o.setPaymentMode("any");
		o.setWeekdays("3, 1,3");
		o.setBenefitType("percent");
		o.setBenefitValue(new BigDecimal("5"));
		o.setMaxBenefit(new BigDecimal("100"));
		o.setRewardUnit("cashback");
		o.setFrequency("unlimited");
		o.setPeriod("none");
		o.setActive(true);
		return o;
	}

	private static void refused(Runnable call) {
		assertEquals(BaseError.INVALID_REQUEST, assertThrows(KarthiException.class, call::run).getMessage());
	}

	@Test
	void addsAnOfferWithCleanValues() {
		service.saveOffer(swiggy());
		ArgumentCaptor<OfferDto> saved = ArgumentCaptor.forClass(OfferDto.class);
		verify(dao).insertOffer(eq(USER), saved.capture());
		OfferDto offer = saved.getValue();
		assertEquals("5% on Swiggy", offer.getTitle());
		assertEquals("swiggy,instamart", offer.getMerchants());
		assertEquals("1,3", offer.getWeekdays());
		assertEquals(new BigDecimal("5.00"), offer.getBenefitValue());
		assertEquals("to_verify", offer.getVerifyStatus());
		assertEquals("auto", offer.getApplyMode());
		assertNull(offer.getId());
	}

	@Test
	void changesAnExistingOffer() {
		OfferDto request = swiggy();
		request.setId(OFFER);
		service.saveOffer(request);
		verify(dao).updateOffer(eq(USER), any());
		verify(dao, never()).insertOffer(any(), any());
	}

	@Test
	void anAccountThatIsNotTheUsersIsRefused() {
		when(dao.insertOffer(eq(USER), any())).thenReturn(false);
		assertEquals(BaseError.WEALTH_ACCOUNT_NOT_FOUND, assertThrows(KarthiException.class, () -> service.saveOffer(swiggy())).getMessage());
	}

	@Test
	void anOfferThatIsNotTheUsersIsRefused() {
		OfferDto request = swiggy();
		request.setId(OFFER);
		when(dao.updateOffer(eq(USER), any())).thenReturn(false);
		refused(() -> service.saveOffer(request));
	}

	@Test
	void refusesValuesOutOfRange() {
		OfferDto noTitle = swiggy();
		noTitle.setTitle("  ");
		refused(() -> service.saveOffer(noTitle));
		OfferDto over100 = swiggy();
		over100.setBenefitValue(new BigDecimal("101"));
		refused(() -> service.saveOffer(over100));
		OfferDto zero = swiggy();
		zero.setBenefitValue(BigDecimal.ZERO);
		refused(() -> service.saveOffer(zero));
		OfferDto badDay = swiggy();
		badDay.setWeekdays("7");
		refused(() -> service.saveOffer(badDay));
		OfferDto badMode = swiggy();
		badMode.setPaymentMode("cash");
		refused(() -> service.saveOffer(badMode));
		OfferDto badAccount = swiggy();
		badAccount.setAccountId("not-an-id");
		refused(() -> service.saveOffer(badAccount));
		OfferDto points = swiggy();
		points.setRewardUnit("points");
		refused(() -> service.saveOffer(points));
		OfferDto backwards = swiggy();
		backwards.setValidFrom("2027-01-01");
		backwards.setValidTo("2026-12-01");
		refused(() -> service.saveOffer(backwards));
		OfferDto badDate = swiggy();
		badDate.setValidFrom("01/12/2026");
		refused(() -> service.saveOffer(badDate));
		OfferDto minAboveMax = swiggy();
		minAboveMax.setMinSpend(new BigDecimal("500"));
		minAboveMax.setMaxSpend(new BigDecimal("100"));
		refused(() -> service.saveOffer(minAboveMax));
		verify(dao, never()).insertOffer(any(), any());
	}

	@Test
	void aBlockOfferNeedsItsBlockAndOthersDropIt() {
		OfferDto block = swiggy();
		block.setBenefitType("per_block");
		block.setBenefitValue(new BigDecimal("2"));
		refused(() -> service.saveOffer(block));
		OfferDto flat = swiggy();
		flat.setBenefitType("flat");
		flat.setBlockAmount(new BigDecimal("100"));
		service.saveOffer(flat);
		ArgumentCaptor<OfferDto> saved = ArgumentCaptor.forClass(OfferDto.class);
		verify(dao).insertOffer(eq(USER), saved.capture());
		assertNull(saved.getValue().getBlockAmount());
	}

	@Test
	void limitsOnlyApplyToTheirKind() {
		OfferDto limited = swiggy();
		limited.setFrequency("limited");
		refused(() -> service.saveOffer(limited));
		OfferDto cycle = swiggy();
		cycle.setPeriod("cycle");
		refused(() -> service.saveOffer(cycle));
		OfferDto unlimited = swiggy();
		unlimited.setMaxUses(5);
		unlimited.setCycleDay(9);
		unlimited.setPeriodMaxUses(3);
		service.saveOffer(unlimited);
		ArgumentCaptor<OfferDto> saved = ArgumentCaptor.forClass(OfferDto.class);
		verify(dao).insertOffer(eq(USER), saved.capture());
		assertNull(saved.getValue().getMaxUses());
		assertNull(saved.getValue().getCycleDay());
		assertNull(saved.getValue().getPeriodMaxUses());
	}

	@Test
	void deletesOnlyTheUsersOwnOffer() {
		IdRequestDto request = new IdRequestDto();
		request.setId(OFFER);
		when(dao.deleteOffer(USER, OFFER)).thenReturn(true);
		service.deleteOffer(request);
		verify(dao).deleteOffer(USER, OFFER);
		when(dao.deleteOffer(USER, OFFER)).thenReturn(false);
		refused(() -> service.deleteOffer(request));
		IdRequestDto bad = new IdRequestDto();
		bad.setId("x");
		refused(() -> service.deleteOffer(bad));
	}

	@Test
	void viewIsServedThroughTheCacheAndNotBuiltWhenKept() {
		com.wealth.common.model.dto.reward.RewardsViewDto kept = new com.wealth.common.model.dto.reward.RewardsViewDto();
		when(nexus.remember(eq(com.wealth.bss.constants.WealthServiceConstants.NEXUS_READ_REWARDS), any(), any(), any(), any())).thenReturn(kept);
		assertEquals(kept, service.view());
		verify(dao, never()).findCreditByAccount(any());
	}

	@Test
	void savingOrDeletingAnOfferDropsTheKeptView() {
		service.saveOffer(swiggy());
		IdRequestDto id = new IdRequestDto();
		id.setId(OFFER);
		when(dao.deleteOffer(USER, OFFER)).thenReturn(true);
		service.deleteOffer(id);
		verify(nexus, org.mockito.Mockito.times(2)).evict(com.wealth.bss.constants.WealthServiceConstants.NEXUS_READ_REWARDS, USER);
	}

	@Test
	void eachArrivedCashbackClosesOneExpectedCashbackAndAFailureKeepsTheScreen() {
		when(nexus.remember(any(), any(), any(), any(), any())).thenAnswer(call -> ((java.util.function.Supplier<?>) call.getArgument(4)).get());
		when(dao.findCashbackMatches(USER, 60)).thenReturn(List.of(java.util.Map.entry("use1", "creditA"), java.util.Map.entry("use1", "creditB"), java.util.Map.entry("use2", "creditA"),
				java.util.Map.entry("use2", "creditB")));
		when(dao.linkCashback(eq(USER), any(), any())).thenReturn(true);
		service.view();
		verify(dao).linkCashback(USER, "use1", "creditA");
		verify(dao).linkCashback(USER, "use2", "creditB");
		verify(dao, org.mockito.Mockito.times(2)).linkCashback(any(), any(), any());

		when(dao.findCashbackMatches(USER, 60)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("read only"));
		assertEquals(BigDecimal.ZERO, service.view().getCredited());
	}
}

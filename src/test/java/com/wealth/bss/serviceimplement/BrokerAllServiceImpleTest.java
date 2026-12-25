package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.serviceinterface.IfBrokerHoldingsService;
import com.wealth.bss.serviceinterface.IfInvestmentsService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.BrokerFetchAllDto;
import com.wealth.common.model.dto.invest.InvestmentsDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class BrokerAllServiceImpleTest {

	private final IfInvestmentsService investments = mock(IfInvestmentsService.class);
	private final InvestmentsDto all = new InvestmentsDto();

	@BeforeEach
	void user() {
		RequestHeaderUtil.setUserId("user-1");
		when(investments.list()).thenReturn(all);
	}

	@AfterEach
	void clear() {
		RequestHeaderUtil.clear();
	}

	private static IfBrokerHoldingsService broker(String provider, boolean connected, String note) {
		IfBrokerHoldingsService broker = mock(IfBrokerHoldingsService.class);
		when(broker.brokerProvider()).thenReturn(provider);
		when(broker.brokerConnected()).thenReturn(connected);
		when(broker.brokerNote()).thenReturn(note);
		return broker;
	}

	private static void row(BrokerFetchAllDto result, int index, String provider, String state, String note) {
		assertEquals(provider, result.getBrokers().get(index).getProvider());
		assertEquals(state, result.getBrokers().get(index).getState());
		assertEquals(note, result.getBrokers().get(index).getNote());
	}

	@Test
	void everyConnectedBrokerIsFetchedForTheCallerAndOneFailureNeverStopsTheOthers() {
		IfBrokerHoldingsService works = broker("a", true, "12 holdings, 1 closed; cash not read");
		AtomicReference<String> user = new AtomicReference<>();
		doAnswer(call -> {
			user.set(RequestHeaderUtil.getUserId());
			return null;
		}).when(works).fetchHoldings();
		IfBrokerHoldingsService off = broker("b", false, null);
		IfBrokerHoldingsService signIn = broker("c", true, "Failed: C asks you to sign in again");
		doThrow(new KarthiException(BaseError.BROKER_SIGN_IN_NEEDED)).when(signIn).fetchHoldings();
		IfBrokerHoldingsService down = broker("d", true, "3 holdings, 0 closed");
		doThrow(new KarthiException(BaseError.BROKER_FETCH_FAILED)).when(down).fetchHoldings();
		IfBrokerHoldingsService noted = broker("e", true, "Failed: refused");
		IfBrokerHoldingsService broken = broker("f", true, null);
		doThrow(new IllegalArgumentException("secret detail")).when(broken).fetchHoldings();

		BrokerFetchAllDto result = new BrokerAllServiceImple(List.of(works, off, signIn, down, noted, broken), investments, 5000).fetchAll();

		row(result, 0, "a", "done", "12 holdings, 1 closed; cash not read");
		row(result, 1, "b", "not_connected", null);
		row(result, 2, "c", "sign_in_needed", "Failed: C asks you to sign in again");
		row(result, 3, "d", "failed", null);
		row(result, 4, "e", "failed", "Failed: refused");
		row(result, 5, "f", "failed", null);
		verify(off, never()).fetchHoldings();
		assertEquals("user-1", user.get());
		assertSame(all, result.getInvestments());
		org.mockito.InOrder order = inOrder(works, investments);
		order.verify(works).fetchHoldings();
		order.verify(investments).list();
	}

	@Test
	void aBrokerThatIsStillBusyIsShownAsRunningAndTheHoldingsAreReturned() {
		CountDownLatch release = new CountDownLatch(1);
		IfBrokerHoldingsService slow = broker("slow", true, null);
		doAnswer(call -> release.await(10, java.util.concurrent.TimeUnit.SECONDS)).when(slow).fetchHoldings();
		IfBrokerHoldingsService quick = broker("quick", true, "1 holding, 0 closed");

		BrokerFetchAllDto result = new BrokerAllServiceImple(List.of(slow, quick), investments, 300).fetchAll();
		release.countDown();

		row(result, 0, "slow", "running", null);
		assertNull(result.getBrokers().get(0).getNote());
		row(result, 1, "quick", "done", "1 holding, 0 closed");
		assertSame(all, result.getInvestments());
	}

	@Test
	void withoutASignedInUserNothingIsFetched() {
		RequestHeaderUtil.clear();
		IfBrokerHoldingsService broker = broker("a", true, null);
		assertThrows(KarthiException.class, () -> new BrokerAllServiceImple(List.of(broker), investments, 300).fetchAll());
		verify(broker, never()).fetchHoldings();
	}
}

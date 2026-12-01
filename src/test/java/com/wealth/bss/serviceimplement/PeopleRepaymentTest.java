package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthPeopleDao;
import com.wealth.bss.common.model.entity.WealthPersonAliasEntity;
import com.wealth.bss.common.model.entity.WealthPersonEntity;
import com.wealth.bss.common.model.entity.WealthPersonEntryEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.people.AliasLinkRequestDto;
import com.wealth.common.model.dto.people.AliasLinkResultDto;
import com.wealth.common.model.dto.people.AliasOptionsDto;
import com.wealth.common.model.dto.people.PeopleOverviewDto;
import com.wealth.common.model.dto.people.PossibleRepaymentDto;
import com.wealth.common.model.dto.people.RepaymentDecideRequestDto;
import com.wealth.common.model.dto.people.RepaymentDecideResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// The "is this money a repayment?" check and linking a sender (name or UPI id) to a Lend person.
class PeopleRepaymentTest {

	private static final String USER = "2a7014a8-9cf0-4d39-bed2-c83a83eddf0c";
	private static final String LAVANYA = "11111111-1111-1111-1111-111111111111";
	private static final String ARUN = "22222222-2222-2222-2222-222222222222";
	private static final String TX = "33333333-3333-3333-3333-333333333333";

	private IfWealthPeopleDao dao;
	private IfNexusReadService nexus;
	private PeopleServiceImple service;

	@BeforeEach
	@SuppressWarnings({ "unchecked", "rawtypes" })
	void setUp() {
		dao = mock(IfWealthPeopleDao.class);
		nexus = mock(IfNexusReadService.class);
		org.mockito.stubbing.Answer<Object> answer = invocation -> {
			com.wealth.common.model.dto.CachedValueDto cached = new com.wealth.common.model.dto.CachedValueDto();
			cached.setData(((java.util.function.Supplier<?>) invocation.getArgument(2)).get());
			cached.setFetchedAt(java.sql.Timestamp.valueOf("2026-11-27 10:00:00"));
			return cached;
		};
		when(nexus.read(any(), any(Class.class), any(java.util.function.Supplier.class))).thenAnswer(answer);
		when(nexus.hardRefresh(any(), any(Class.class), any(java.util.function.Supplier.class))).thenAnswer(answer);
		service = new PeopleServiceImple(dao, nexus, Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC));
		RequestHeaderUtil.setUserId(USER);
		WealthPersonEntity lavanya = person(LAVANYA, "Lavanya");
		WealthPersonEntity arun = person(ARUN, "Arun S");
		when(dao.findPeople(any())).thenReturn(List.of(lavanya, arun));
		when(dao.findPerson(USER, LAVANYA)).thenReturn(lavanya);
		when(dao.findPerson(USER, ARUN)).thenReturn(arun);
		// Lavanya was lent 5000 and has paid nothing back; Arun owes nothing
		when(dao.findEntries(any())).thenReturn(List.of(entry(LAVANYA, "out", "5000.00", "2026-10-01")));
		when(dao.findAliases(any())).thenReturn(List.of());
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static WealthPersonEntity person(String id, String name) {
		WealthPersonEntity p = new WealthPersonEntity();
		p.setId(id);
		p.setName(name);
		p.setKind("person");
		p.setStatus("open");
		return p;
	}

	private static WealthPersonEntryEntity entry(String personId, String direction, String amount, String on) {
		WealthPersonEntryEntity e = new WealthPersonEntryEntity();
		e.setId("e-" + personId + direction);
		e.setPersonId(personId);
		e.setDirection(direction);
		e.setAmount(new BigDecimal(amount));
		e.setOn(on);
		e.setStatus("active");
		return e;
	}

	private static WealthTransactionEntity income(String id, String description, String amount, String day) {
		WealthTransactionEntity t = new WealthTransactionEntity();
		t.setId(id);
		t.setDescription(description);
		t.setCategory("Bank SMS");
		t.setKind("income");
		t.setAmount(new BigDecimal(amount));
		t.setDay(day);
		return t;
	}

	private static void code(String expected, Runnable call) {
		assertEquals(expected, assertThrows(KarthiException.class, call::run).getMessage());
	}

	@Test
	void moneyFromSomeoneWhoOwesIsListedAsAPossibleRepayment() {
		when(dao.findPossibleRepayments(eq(USER), anyString())).thenReturn(List.of(
				income(TX, "Received from Lavanya (UPI ref 123456; transaction SBI123)", "2000.00", "2026-11-25"),
				income("t2", "Received from Arun S via PhonePe", "100.00", "2026-11-24"),
				income("t3", "Salary credit", "50000.00", "2026-11-01")));

		PeopleOverviewDto overview = service.refresh();

		// Lavanya owes 5000, so her credit is listed; Arun owes nothing and a salary names nobody
		assertEquals(1, overview.getPossibleRepayments().size());
		PossibleRepaymentDto p = overview.getPossibleRepayments().get(0);
		assertEquals(TX, p.getTransactionId());
		assertEquals(LAVANYA, p.getPersonId());
		assertEquals("Lavanya", p.getPersonName());
		assertEquals(new BigDecimal("2000.00"), p.getAmount());
		assertEquals(new BigDecimal("5000.00"), p.getOwed().setScale(2));
		// only the last 90 days are looked at
		verify(dao).findPossibleRepayments(USER, "2026-08-29");
	}

	@Test
	void aSavedAliasOrUpiIdMakesTheSameSenderRecognisedNextTime() {
		WealthPersonAliasEntity alias = new WealthPersonAliasEntity();
		alias.setPersonId(LAVANYA);
		alias.setAlias("lav@okaxis");
		WealthPersonAliasEntity name = new WealthPersonAliasEntity();
		name.setPersonId(LAVANYA);
		name.setAlias("Lavi");
		when(dao.findAliases(any())).thenReturn(List.of(alias, name));
		when(dao.findPossibleRepayments(eq(USER), anyString())).thenReturn(List.of(income(TX, "UPI/998877/lav@okaxis/payment", "300.00", "2026-11-26"), income("t2", "Received from Lavi", "10.00", "2026-11-26")));

		assertEquals(2, service.refresh().getPossibleRepayments().size());
	}

	@Test
	void yesStoresAPaidBackLineLinkedToTheTransactionAndDropsTheCaches() {
		WealthTransactionEntity tx = income(TX, "Received from Lavanya (UPI ref 1)", "2000.00", "2026-11-25");
		when(dao.findTransactionOf(USER, TX)).thenReturn(tx);
		when(dao.findRepaymentCandidate(USER, TX)).thenReturn(tx);
		when(dao.acceptRepayment(eq(USER), eq(LAVANYA), any())).thenReturn(true);

		RepaymentDecideResultDto result = service.decideRepayment(decision(LAVANYA, true));

		verify(dao).acceptRepayment(eq(USER), eq(LAVANYA), argThat((WealthPersonEntryEntity e) -> "in".equals(e.getDirection()) && new BigDecimal("2000.00").equals(e.getAmount()) && "2026-11-25".equals(e.getOn())
				&& TX.equals(e.getTransactionId())));
		verify(nexus).evict("people", USER);
		verify(nexus).evict("transactions", USER);
		assertTrue(result.isStored());
		assertTrue(result.isRepayment());
		assertEquals(new BigDecimal("3000.00"), result.getOwed());
		assertEquals("Lavanya", result.getPerson());
	}

	@Test
	void noIsRememberedAndNothingIsCountedAsPaidBack() {
		WealthTransactionEntity tx = income(TX, "Received from Lavanya", "2000.00", "2026-11-25");
		when(dao.findTransactionOf(USER, TX)).thenReturn(tx);
		when(dao.findRepaymentCandidate(USER, TX)).thenReturn(tx);
		when(dao.declineRepayment(eq(USER), eq(LAVANYA), any())).thenReturn(true);

		RepaymentDecideResultDto result = service.decideRepayment(decision(LAVANYA, false));

		verify(dao).declineRepayment(eq(USER), eq(LAVANYA), any());
		verify(dao, never()).acceptRepayment(anyString(), anyString(), any());
		assertTrue(result.isStored());
		assertFalse(result.isRepayment());
		assertEquals(new BigDecimal("5000.00"), result.getOwed().setScale(2));
	}

	@Test
	void answeringTwiceStoresNothing() {
		when(dao.findTransactionOf(USER, TX)).thenReturn(income(TX, "Received from Lavanya", "2000.00", "2026-11-25"));
		when(dao.findRepaymentCandidate(USER, TX)).thenReturn(null);

		RepaymentDecideResultDto result = service.decideRepayment(decision(LAVANYA, true));

		assertFalse(result.isStored());
		verify(dao, never()).acceptRepayment(anyString(), anyString(), any());
		verify(dao, never()).declineRepayment(anyString(), anyString(), any());
	}

	@Test
	void theTransactionMustNameThatPersonAndThePersonMustOweOnYes() {
		WealthTransactionEntity other = income(TX, "Received from Arun S", "100.00", "2026-11-25");
		when(dao.findTransactionOf(USER, TX)).thenReturn(other);
		when(dao.findRepaymentCandidate(USER, TX)).thenReturn(other);
		// money from Arun cannot be answered for Lavanya
		code(BaseError.REPAYMENT_INVALID, () -> service.decideRepayment(decision(LAVANYA, true)));
		// Arun owes nothing, so Yes is refused, but No is fine
		code(BaseError.REPAYMENT_INVALID, () -> service.decideRepayment(decision(ARUN, true)));
		when(dao.declineRepayment(eq(USER), eq(ARUN), any())).thenReturn(true);
		assertTrue(service.decideRepayment(decision(ARUN, false)).isStored());
		// not incoming money, not the caller's, unknown person
		WealthTransactionEntity spend = income(TX, "Lavanya", "1.00", "2026-11-25");
		spend.setKind("expense");
		when(dao.findTransactionOf(USER, TX)).thenReturn(spend);
		code(BaseError.REPAYMENT_INVALID, () -> service.decideRepayment(decision(LAVANYA, true)));
		when(dao.findTransactionOf(USER, TX)).thenReturn(null);
		code(BaseError.REPAYMENT_INVALID, () -> service.decideRepayment(decision(LAVANYA, true)));
		when(dao.findPerson(USER, LAVANYA)).thenReturn(null);
		code(BaseError.PERSON_NOT_FOUND, () -> service.decideRepayment(decision(LAVANYA, true)));
		code(BaseError.INVALID_REQUEST, () -> service.decideRepayment(null));
		RepaymentDecideRequestDto noAnswer = decision(LAVANYA, true);
		noAnswer.setRepayment(null);
		code(BaseError.INVALID_REQUEST, () -> service.decideRepayment(noAnswer));
	}

	private static RepaymentDecideRequestDto decision(String personId, boolean repayment) {
		RepaymentDecideRequestDto r = new RepaymentDecideRequestDto();
		r.setTransactionId(TX);
		r.setPersonId(personId);
		r.setRepayment(repayment);
		return r;
	}

	@Test
	void aTransactionOffersItsSenderNameAndUpiIdAndWhoItAlreadyPointsTo() {
		when(dao.findTransactionOf(USER, TX)).thenReturn(income(TX, "Received from Mr Lavanya (UPI ref 123456; transaction SBI)", "1.00", "2026-11-25"));
		IdRequestDto request = new IdRequestDto();
		request.setId(TX);

		AliasOptionsDto options = service.aliasOptions(request);

		assertEquals("Lavanya", options.getName());
		assertNull(options.getUpi());
		assertEquals(LAVANYA, options.getPersonId());
		assertEquals("Lavanya", options.getPersonName());

		when(dao.findTransactionOf(USER, TX)).thenReturn(income(TX, "UPI/55/Sam K/sam.k@okhdfcbank/ref", "1.00", "2026-11-25"));
		AliasOptionsDto upi = service.aliasOptions(request);
		assertEquals("sam.k@okhdfcbank", upi.getUpi());
		assertNull(upi.getPersonId());

		when(dao.findTransactionOf(USER, TX)).thenReturn(null);
		code(BaseError.ALIAS_INVALID, () -> service.aliasOptions(request));
	}

	@Test
	void linkingSavesTheChosenNameAndUpiIdForThePerson() {
		when(dao.findTransactionOf(USER, TX)).thenReturn(income(TX, "Received from Sam Kumar (UPI sam.k@okhdfcbank ref 9)", "1.00", "2026-11-25"));
		WealthPersonAliasEntity saved = new WealthPersonAliasEntity();
		saved.setPersonId(LAVANYA);
		saved.setAlias("Sam Kumar");
		when(dao.findAliases(any())).thenReturn(List.of(saved));

		AliasLinkResultDto result = service.linkAlias(link(LAVANYA, "Sam Kumar", "SAM.K@okhdfcbank"));

		verify(dao).addAliases(eq(USER), eq(LAVANYA), argThat((List<String> l) -> l.equals(List.of("Sam Kumar", "sam.k@okhdfcbank"))));
		verify(nexus).evict("people", USER);
		assertEquals("Lavanya", result.getPerson());
		assertEquals(List.of("Sam Kumar"), result.getAliases());
	}

	@Test
	void linkingRefusesWhatTheTransactionDoesNotOfferAndAnAliasOfSomeoneElse() {
		when(dao.findTransactionOf(USER, TX)).thenReturn(income(TX, "Received from Sam Kumar", "1.00", "2026-11-25"));
		code(BaseError.ALIAS_INVALID, () -> service.linkAlias(link(LAVANYA, "Somebody Else")));
		when(dao.findAliasOwner(USER, "sam kumar")).thenReturn(ARUN);
		code(BaseError.ALIAS_TAKEN, () -> service.linkAlias(link(LAVANYA, "Sam Kumar")));
		when(dao.findAliasOwner(USER, "sam kumar")).thenReturn(null);
		// the name of another person cannot become an alias
		when(dao.findTransactionOf(USER, TX)).thenReturn(income(TX, "Received from Arun S", "1.00", "2026-11-25"));
		code(BaseError.ALIAS_TAKEN, () -> service.linkAlias(link(LAVANYA, "Arun S")));
		// a person's own name needs no alias; nothing is stored
		when(dao.findTransactionOf(USER, TX)).thenReturn(income(TX, "Received from Lavanya", "1.00", "2026-11-25"));
		service.linkAlias(link(LAVANYA, "Lavanya"));
		verify(dao, never()).addAliases(anyString(), anyString(), anyList());
		code(BaseError.INVALID_REQUEST, () -> service.linkAlias(link(LAVANYA)));
		code(BaseError.INVALID_REQUEST, () -> service.linkAlias(link(LAVANYA, "a", "b", "c", "d")));
		code(BaseError.INVALID_REQUEST, () -> service.linkAlias(null));
		when(dao.findPerson(USER, LAVANYA)).thenReturn(null);
		code(BaseError.PERSON_NOT_FOUND, () -> service.linkAlias(link(LAVANYA, "Lavanya")));
	}

	private static AliasLinkRequestDto link(String personId, String... aliases) {
		AliasLinkRequestDto r = new AliasLinkRequestDto();
		r.setTransactionId(TX);
		r.setPersonId(personId);
		r.setAliases(List.of(aliases));
		return r;
	}

	@Test
	void senderNamesAreCleanedOfChannelWordsAndNumbers() {
		assertEquals("Lavanya", PeopleServiceImple.senderName("Lavanya — UPI transfer from Slice Savings ••3731; UPI ref 1"));
		assertEquals("Sakthivel Chinnathambi", PeopleServiceImple.senderName("Mr Sakthivel Chinnathambi — Paytm UPI from Slice Savings"));
		assertEquals("Arun S", PeopleServiceImple.senderName("Transfer received from Mr Arun S via PhonePe (UPI ref 1)"));
		assertNull(PeopleServiceImple.senderName("UPI/12345/pay"));
		assertNull(PeopleServiceImple.senderName("NEFT"));
		assertNull(PeopleServiceImple.senderName(null));
	}
}

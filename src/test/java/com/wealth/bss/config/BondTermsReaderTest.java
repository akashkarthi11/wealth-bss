package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wealth.common.model.dto.invest.BondLookupDto;
import com.wealth.common.model.dto.invest.BondSourceDto;
import com.wealth.common.model.dto.invest.BondTermsDto;

class BondTermsReaderTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String ISIN = "INE00XL07015";

	// A page as Exa sends it: the summary is text that holds JSON.
	private static BondSourceDto page(String url, String summary) {
		ObjectNode result = MAPPER.createObjectNode();
		result.put("url", url);
		result.put("title", "Title of " + url);
		if (summary != null) {
			result.put("summary", summary);
		}
		return BondTermsReader.page(result);
	}

	private static BondLookupDto agreed(String wantedIsin, BondSourceDto... pages) {
		BondLookupDto result = new BondLookupDto();
		result.getSources().addAll(List.of(pages));
		BondTermsReader.agree(result, wantedIsin);
		return result;
	}

	@Test
	void aPageSummaryIsReadIntoTermsWithPercentSignsCommasAndOtherWordingsUnderstood() {
		BondTermsDto terms = page("https://a.example/bond", "```json\n{\"isin\":\"ine00xl07015\",\"issuer\":\"B.N. Agritech Limited\",\"faceValue\":\"10,000\",\"couponPercent\":\"9.75%\","
				+ "\"couponType\":\"Fixed\",\"payoutFrequency\":\"Semi-Annual\",\"issueDate\":\"2025-11-27\",\"maturityDate\":\"2028-11-27\",\"secured\":true,"
				+ "\"seniority\":\"Senior Secured\",\"rating\":\"A\",\"ratingAgency\":\"Acuite\"}\n```").getTerms();

		assertEquals(ISIN, terms.getIsin());
		assertEquals("B.N. Agritech Limited", terms.getIssuer());
		assertEquals(0, new BigDecimal("10000").compareTo(terms.getFaceValue()));
		assertEquals(0, new BigDecimal("9.75").compareTo(terms.getCouponPercent()));
		assertEquals("fixed", terms.getCouponType());
		assertEquals("half_yearly", terms.getPayoutFrequency());
		assertEquals("2025-11-27", terms.getIssueDate());
		assertEquals("2028-11-27", terms.getMaturityDate());
		assertEquals(Boolean.TRUE, terms.getSecured());
		assertEquals("senior", terms.getSeniority());
		assertEquals("A", terms.getRating());
		assertEquals("Acuite", terms.getRatingAgency());
	}

	@Test
	void whatAPageDoesNotStateOrStatesBadlyIsLeftEmptyAndAPageWithNothingHasNoTerms() {
		BondTermsDto terms = page("https://a.example", "{\"isin\":\"not an isin\",\"faceValue\":0,\"couponPercent\":120,\"payoutFrequency\":\"sometimes\","
				+ "\"maturityDate\":\"27 Nov 2028\",\"issueDate\":null,\"rating\":\"null\",\"issuer\":\"Some Issuer\"}").getTerms();

		assertNull(terms.getIsin());
		assertNull(terms.getFaceValue());
		assertNull(terms.getCouponPercent());
		assertNull(terms.getPayoutFrequency());
		assertNull(terms.getMaturityDate());
		assertNull(terms.getIssueDate());
		assertNull(terms.getRating());
		assertNull(terms.getSecured());
		assertEquals("Some Issuer", terms.getIssuer());

		assertNull(page("https://b.example", "This page is about something else.").getTerms());
		assertNull(page("https://c.example", "{\"isin\":null,\"issuer\":null}").getTerms());
		BondSourceDto bare = page("https://d.example", null);
		assertNull(bare.getTerms());
		assertEquals("https://d.example", bare.getUrl());
		assertEquals("Title of https://d.example", bare.getTitle());
		assertEquals("", page("javascript:alert(1)", "{\"couponPercent\":9.75}").getUrl());
	}

	@Test
	void theWordsForHowOftenInterestIsPaidAreMappedToTheStoredOnes() {
		assertEquals("monthly", BondTermsReader.frequency("Monthly"));
		assertEquals("quarterly", BondTermsReader.frequency("every quarter"));
		assertEquals("half_yearly", BondTermsReader.frequency("half-yearly"));
		assertEquals("half_yearly", BondTermsReader.frequency("semi annually"));
		assertEquals("yearly", BondTermsReader.frequency("Annual"));
		assertEquals("yearly", BondTermsReader.frequency("yearly"));
		assertEquals("on_maturity", BondTermsReader.frequency("cumulative"));
		assertEquals("on_maturity", BondTermsReader.frequency("on_maturity"));
		assertNull(BondTermsReader.frequency(null));
	}

	@Test
	void eachFieldTakesTheValueMostPagesGiveAndTheDifferencesAreListed() {
		BondLookupDto result = agreed(ISIN,
				page("https://one.example", "{\"isin\":\"" + ISIN + "\",\"issuer\":\"B.N. Agritech Limited\",\"faceValue\":10000,\"couponPercent\":10,\"payoutFrequency\":\"quarterly\",\"maturityDate\":\"2028-11-27\"}"),
				page("https://two.example", "{\"issuer\":\"BN Agritech Ltd\",\"faceValue\":10000.00,\"couponPercent\":9.75,\"payoutFrequency\":\"quarterly\",\"maturityDate\":\"2028-11-27\",\"rating\":\"A\"}"),
				page("https://three.example", "{\"issuer\":\"BN Agritech Ltd.\",\"couponPercent\":9.750,\"issueDate\":\"2025-11-27\"}"));

		BondTermsDto terms = result.getTerms();
		assertTrue(result.isFound());
		assertEquals(ISIN, terms.getIsin());
		assertEquals("B.N. Agritech Limited", terms.getIssuer());
		assertEquals(0, new BigDecimal("10000").compareTo(terms.getFaceValue()));
		assertEquals(0, new BigDecimal("9.75").compareTo(terms.getCouponPercent()));
		assertEquals("quarterly", terms.getPayoutFrequency());
		assertEquals("2028-11-27", terms.getMaturityDate());
		assertEquals("2025-11-27", terms.getIssueDate());
		assertEquals("A", terms.getRating());
		assertEquals(List.of("Coupon rate: 10% on 1 page, 9.75% on 2 pages"), result.getDisagreements());
		assertEquals(List.of("Issue date"), result.getUnconfirmed());
		assertEquals(List.of("https://one.example", "https://two.example", "https://three.example"), terms.getSourceUrls());
	}

	@Test
	void theInstalmentsMostPagesGiveAreKeptAndTheBondIsMarkedRepaidInParts() {
		String three = "\"repaymentParts\":[{\"date\":\"2027-06-30\",\"percent\":\"30%\"},{\"date\":\"2026-12-30\",\"percent\":30},{\"date\":\"2028-06-30\",\"percent\":40}]";
		String other = "\"repaymentParts\":[{\"date\":\"2026-12-30\",\"percent\":50},{\"date\":\"2028-06-30\",\"percent\":50}]";
		BondLookupDto result = agreed(null, page("https://one.example", "{\"maturityDate\":\"2028-06-30\"," + three + "}"),
				page("https://two.example", "{\"faceValue\":1000," + three + "}"), page("https://three.example", "{\"faceValue\":1000," + other + "}"));

		BondTermsDto terms = result.getTerms();
		assertEquals("in_parts", terms.getRepayment());
		assertEquals(List.of("2026-12-30 30", "2027-06-30 30", "2028-06-30 40"), terms.getParts().stream().map(part -> part.getDueOn() + " " + part.getPercent().stripTrailingZeros().toPlainString()).toList());
		assertEquals(1, result.getDisagreements().stream().filter(text -> text.startsWith("Principal repayment parts")).count());
	}

	@Test
	void aListWithOneBadInstalmentIsDroppedWhole() {
		BondSourceDto bad = page("https://one.example", "{\"faceValue\":1000,\"repaymentParts\":[{\"date\":\"2026-12-30\",\"percent\":50},{\"date\":\"soon\",\"percent\":50}]}");

		assertTrue(bad.getTerms().getParts().isEmpty());
		assertTrue(BondTermsReader.parts(MAPPER.createObjectNode().path("none")).isEmpty());
	}

	@Test
	void aPageAboutAnotherIsinIsNotCountedWhenAnIsinWasLookedUp() {
		BondSourceDto other = page("https://other.example", "{\"isin\":\"INE00XL07023\",\"couponPercent\":11,\"maturityDate\":\"2027-05-27\"}");
		BondSourceDto ours = page("https://ours.example", "{\"isin\":\"" + ISIN + "\",\"couponPercent\":9.75,\"maturityDate\":\"2028-11-27\"}");

		BondLookupDto byIsin = agreed(ISIN, other, ours);
		assertEquals(0, new BigDecimal("9.75").compareTo(byIsin.getTerms().getCouponPercent()));
		assertEquals("2028-11-27", byIsin.getTerms().getMaturityDate());
		assertEquals(List.of(), byIsin.getDisagreements());
		assertEquals(List.of("https://ours.example"), byIsin.getTerms().getSourceUrls());

		BondLookupDto byName = agreed(null, other, ours);
		assertEquals("INE00XL07023", byName.getTerms().getIsin());
		assertEquals(3, byName.getDisagreements().size());
		assertEquals("ISIN: INE00XL07023 on 1 page, INE00XL07015 on 1 page", byName.getDisagreements().get(0));
	}

	@Test
	void nothingIsFoundWhenNoPageStatesATermThatDrivesThePayouts() {
		BondLookupDto result = agreed(ISIN, page("https://a.example", "{\"issuer\":\"Some Issuer\",\"rating\":\"A\"}"), page("https://b.example", "no json"));

		assertFalse(result.isFound());
		assertEquals("Some Issuer", result.getTerms().getIssuer());
		assertEquals(2, result.getSources().size());
	}

	@Test
	void theSummaryShapeAsksForEveryTermAndOffersTheStoredWordsForThePayoutFrequency() {
		ObjectNode schema = BondTermsReader.schema();

		assertEquals("object", schema.path("type").asText());
		for (String field : List.of("isin", "issuer", "faceValue", "couponPercent", "couponType", "payoutFrequency", "issueDate", "maturityDate", "secured", "seniority", "rating", "ratingAgency")) {
			assertTrue(schema.path("properties").has(field), field);
		}
		assertEquals(5, schema.path("properties").path("payoutFrequency").path("enum").size());
		assertTrue(BondTermsReader.summaryQuestion(ISIN).contains(ISIN));
		assertTrue(BondTermsReader.searchQuery(ISIN).startsWith(ISIN));
	}
}

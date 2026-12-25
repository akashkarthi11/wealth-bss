package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

// The parser against small filings written the way NSE files them (namespaced elements, contexts OneD / OneI / FourD). A real filing (HAL, quarter to 30 Sep 2026) was read once by hand to check
// the names and the figures; these samples keep that shape.
class NseXbrlParserTest {

	private static final String HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><xbrli:xbrl xmlns:xbrli=\"http://www.xbrl.org/2003/instance\" xmlns:in-capmkt=\"http://www.sebi.gov.in/xbrl/in-capmkt\" "
			+ "xmlns:in-bse-shp=\"http://www.sebi.gov.in/xbrl/in-bse-shp\" xmlns:xbrldi=\"http://xbrl.org/2006/xbrldi\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">";
	private static final String CONTEXTS = "<xbrli:context id=\"OneD\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier></xbrli:entity><xbrli:period><xbrli:startDate>2026-07-01</xbrli:startDate>"
			+ "<xbrli:endDate>2026-09-30</xbrli:endDate></xbrli:period></xbrli:context>"
			+ "<xbrli:context id=\"FourD\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier></xbrli:entity><xbrli:period><xbrli:startDate>2026-04-01</xbrli:startDate>"
			+ "<xbrli:endDate>2026-09-30</xbrli:endDate></xbrli:period></xbrli:context>"
			+ "<xbrli:context id=\"OneI\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier></xbrli:entity><xbrli:period><xbrli:instant>2026-09-30</xbrli:instant></xbrli:period></xbrli:context>"
			+ "<xbrli:context id=\"Seg\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier><xbrli:segment><xbrldi:explicitMember dimension=\"d\">m</xbrldi:explicitMember></xbrli:segment>"
			+ "</xbrli:entity><xbrli:period><xbrli:startDate>2026-07-01</xbrli:startDate><xbrli:endDate>2026-09-30</xbrli:endDate></xbrli:period></xbrli:context>";
	private static final String FACTS = "<in-capmkt:RevenueFromOperations contextRef=\"OneD\" unitRef=\"INR\" decimals=\"-5\">76132500000</in-capmkt:RevenueFromOperations>"
			+ "<in-capmkt:ProfitBeforeTax contextRef=\"OneD\" unitRef=\"INR\">24,695,300,000</in-capmkt:ProfitBeforeTax>"
			+ "<in-capmkt:ProfitBeforeTax contextRef=\"Seg\" unitRef=\"INR\">999</in-capmkt:ProfitBeforeTax>"
			+ "<in-capmkt:ProfitLossForPeriodFromContinuingOperations contextRef=\"OneD\" unitRef=\"INR\">18391200000</in-capmkt:ProfitLossForPeriodFromContinuingOperations>"
			+ "<in-capmkt:ProfitLossForPeriod contextRef=\"OneD\" unitRef=\"INR\">19356400000</in-capmkt:ProfitLossForPeriod>"
			+ "<in-capmkt:BasicEarningsLossPerShareFromContinuingAndDiscontinuedOperations contextRef=\"OneD\" unitRef=\"INRPerShare\" decimals=\"INF\">28.94</in-capmkt:BasicEarningsLossPerShareFromContinuingAndDiscontinuedOperations>"
			+ "<in-capmkt:Assets contextRef=\"OneI\" unitRef=\"INR\">1458846600000</in-capmkt:Assets>"
			+ "<in-capmkt:Equity contextRef=\"OneI\" unitRef=\"INR\">440028500000</in-capmkt:Equity>"
			+ "<in-capmkt:NetCashFlowsFromUsedInOperatingActivities contextRef=\"FourD\" unitRef=\"INR\">5000</in-capmkt:NetCashFlowsFromUsedInOperatingActivities>"
			+ "<in-capmkt:Symbol contextRef=\"OneD\">hal</in-capmkt:Symbol>";

	private static String filing(String facts) {
		return HEAD + CONTEXTS + facts + "</xbrli:xbrl>";
	}

	@Test
	void theHeadlineFiguresAreReadFromTheReportingPeriodAndTheBalanceSheetDate() {
		NseXbrlParser.Statement statement = NseXbrlParser.parse(filing(FACTS));

		assertEquals("2026-09", statement.period());
		assertEquals(LocalDate.of(2026, 7, 1), statement.periodStart());
		assertEquals(LocalDate.of(2026, 9, 30), statement.periodEnd());
		assertEquals("OneD", statement.contextRef());
		assertEquals("HAL", statement.symbol(), "the symbol the filing itself gives, in capitals");
		assertEquals(0, new BigDecimal("76132500000").compareTo(statement.figures().get("revenue").value()));
		assertEquals(0, new BigDecimal("24695300000").compareTo(statement.figures().get("profit_before_tax").value()), "commas in a number are ignored");
		assertEquals(0, new BigDecimal("19356400000").compareTo(statement.figures().get("net_profit").value()), "ProfitLossForPeriod comes before the continuing-operations name");
		assertEquals(0, new BigDecimal("28.94").compareTo(statement.figures().get("eps").value()));
		assertEquals("INRPerShare", statement.figures().get("eps").unit());
		assertEquals(0, new BigDecimal("1458846600000").compareTo(statement.figures().get("total_assets").value()));
		assertEquals(0, new BigDecimal("440028500000").compareTo(statement.figures().get("total_equity").value()));
		assertEquals("in-capmkt:RevenueFromOperations", statement.figures().get("revenue").element());
		assertTrue(statement.figures().containsKey("operating_cash_flow"), "the year-to-date cash flow is read when it ends on the same day");
		assertFalse(statement.figures().containsKey("interest_earned"), "a figure the filing does not carry is not made up");
	}

	@Test
	void aFactInADimensionalContextNeverCountsAsTheCompanysFigure() {
		NseXbrlParser.Statement statement = NseXbrlParser.parse(filing("<in-capmkt:RevenueFromOperations contextRef=\"Seg\" unitRef=\"INR\">5</in-capmkt:RevenueFromOperations>"
				+ "<in-capmkt:RevenueFromOperations contextRef=\"OneD\" unitRef=\"INR\">100</in-capmkt:RevenueFromOperations>"));

		assertEquals(0, new BigDecimal("100").compareTo(statement.figures().get("revenue").value()));
	}

	@Test
	void scaleSignAndNilAreHonoured() {
		NseXbrlParser.Statement statement = NseXbrlParser.parse(filing("<in-capmkt:Income contextRef=\"OneD\" unitRef=\"INR\" scale=\"3\">50</in-capmkt:Income>"
				+ "<in-capmkt:ProfitLossForPeriod contextRef=\"OneD\" unitRef=\"INR\" sign=\"-\">120.5</in-capmkt:ProfitLossForPeriod>"
				+ "<in-capmkt:InterestEarned contextRef=\"OneD\" xsi:nil=\"true\"/>"
				+ "<in-capmkt:RevenueFromOperations contextRef=\"OneD\" unitRef=\"INR\">10</in-capmkt:RevenueFromOperations>"));

		assertEquals(0, new BigDecimal("50000").compareTo(statement.figures().get("total_income").value()), "scale 3 means thousands");
		assertEquals(0, new BigDecimal("-120.5").compareTo(statement.figures().get("net_profit").value()));
		assertFalse(statement.figures().containsKey("interest_earned"));
		assertNull(statement.symbol(), "a filing that does not say its symbol gives none");
	}

	@Test
	void withoutTheOneDContextTheShortestCleanPeriodWithFactsIsTheReportingPeriod() {
		String xml = HEAD + "<xbrli:context id=\"A\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier></xbrli:entity><xbrli:period><xbrli:startDate>2026-01-01</xbrli:startDate>"
				+ "<xbrli:endDate>2026-12-31</xbrli:endDate></xbrli:period></xbrli:context><xbrli:context id=\"B\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier></xbrli:entity>"
				+ "<xbrli:period><xbrli:startDate>2026-10-01</xbrli:startDate><xbrli:endDate>2026-12-31</xbrli:endDate></xbrli:period></xbrli:context>"
				+ "<in-capmkt:RevenueFromOperations contextRef=\"A\" unitRef=\"INR\">400</in-capmkt:RevenueFromOperations><in-capmkt:RevenueFromOperations contextRef=\"B\" unitRef=\"INR\">100</in-capmkt:RevenueFromOperations>"
				+ "</xbrli:xbrl>";

		NseXbrlParser.Statement statement = NseXbrlParser.parse(xml);

		assertEquals("2026-12", statement.period());
		assertEquals("B", statement.contextRef());
		assertEquals(0, new BigDecimal("100").compareTo(statement.figures().get("revenue").value()));
	}

	@Test
	void aDocumentThatIsNotASafeXbrlInstanceIsRefused() {
		assertThrows(IllegalArgumentException.class, () -> NseXbrlParser.parse(""));
		assertThrows(IllegalArgumentException.class, () -> NseXbrlParser.parse(null));
		assertThrows(IllegalArgumentException.class, () -> NseXbrlParser.parse("x".repeat(5 * 1024 * 1024 + 1)));
		assertThrows(IllegalArgumentException.class, () -> NseXbrlParser.parse("<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]>" + filing(FACTS)), "no DTD or entity is accepted");
		assertThrows(IllegalArgumentException.class, () -> NseXbrlParser.parse("<html><body>Access Denied</body></html>"), "a page that is not XBRL");
		assertThrows(IllegalArgumentException.class, () -> NseXbrlParser.parse("<xbrli:xbrl xmlns:xbrli=\"http://www.xbrl.org/2003/instance\"><broken>"), "not well formed");
		assertThrows(IllegalArgumentException.class, () -> NseXbrlParser.parse(HEAD + CONTEXTS + "</xbrli:xbrl>"), "no numeric facts");
		assertThrows(IllegalArgumentException.class, () -> NseXbrlParser.parse(filing("<in-capmkt:SomethingElse contextRef=\"OneD\">5</in-capmkt:SomethingElse>")), "none of the headline facts");
	}

	private static String segContext(String id, String start, String end) {
		return "<xbrli:context id=\"" + id + "\"><xbrli:entity><xbrli:identifier scheme=\"x\">X</xbrli:identifier><xbrli:segment><xbrldi:explicitMember dimension=\"d\">m</xbrldi:explicitMember></xbrli:segment></xbrli:entity>"
				+ "<xbrli:period><xbrli:startDate>" + start + "</xbrli:startDate><xbrli:endDate>" + end + "</xbrli:endDate></xbrli:period></xbrli:context>";
	}

	@Test
	void theSegmentTableOfTheQuarterIsReadByNameWithRevenueAndResultAndEmptyRowsAndOtherPeriodsAreLeftOut() {
		String xml = HEAD + CONTEXTS + segContext("OneReportable1D", "2026-07-01", "2026-09-30") + segContext("OneReportable2D", "2026-07-01", "2026-09-30") + segContext("OneReportable3D", "2026-07-01", "2026-09-30")
				+ segContext("TwoReportable1D", "2025-07-01", "2025-09-30") + segContext("OneReportableFinance1D", "2026-07-01", "2026-09-30") + segContext("OneReportableFinance2D", "2026-07-01", "2026-09-30")
				+ FACTS
				+ "<in-capmkt:DescriptionOfReportableSegment contextRef=\"FourReportable1D\">Retail</in-capmkt:DescriptionOfReportableSegment>"
				+ "<in-capmkt:DescriptionOfReportableSegment contextRef=\"FourReportable2D\">Digital</in-capmkt:DescriptionOfReportableSegment>"
				+ "<in-capmkt:DescriptionOfReportableSegment contextRef=\"FourReportable3D\">Unused</in-capmkt:DescriptionOfReportableSegment>"
				+ "<in-capmkt:SegmentRevenue contextRef=\"OneReportable1D\" unitRef=\"INR\">917170000000</in-capmkt:SegmentRevenue>"
				+ "<in-capmkt:SegmentRevenue contextRef=\"OneReportable2D\" unitRef=\"INR\">484860000000</in-capmkt:SegmentRevenue>"
				+ "<in-capmkt:SegmentRevenue contextRef=\"OneReportable3D\" unitRef=\"INR\">0</in-capmkt:SegmentRevenue>"
				+ "<in-capmkt:SegmentRevenue contextRef=\"TwoReportable1D\" unitRef=\"INR\">1</in-capmkt:SegmentRevenue>"
				+ "<in-capmkt:SegmentProfitLossBeforeTaxAndFinanceCosts contextRef=\"OneReportableFinance1D\" unitRef=\"INR\">43000000000</in-capmkt:SegmentProfitLossBeforeTaxAndFinanceCosts>"
				+ "<in-capmkt:SegmentProfitLossBeforeTaxAndFinanceCosts contextRef=\"OneReportableFinance2D\" unitRef=\"INR\">142490000000</in-capmkt:SegmentProfitLossBeforeTaxAndFinanceCosts></xbrli:xbrl>";

		var found = NseXbrlParser.segments(xml);

		assertEquals(2, found.size(), "the empty third row and the other quarter are not segments of this quarter");
		assertEquals("Retail", found.get(0).name());
		assertEquals(new BigDecimal("917170000000"), found.get(0).revenue());
		assertEquals(new BigDecimal("43000000000"), found.get(0).result());
		assertEquals("Digital", found.get(1).name());
		assertEquals(new BigDecimal("142490000000"), found.get(1).result());
	}

	@Test
	void aSingleSegmentCompanyHasNoSegmentTableAndAFilingWithoutFactsHasNoSegmentsEither() {
		assertTrue(NseXbrlParser.segments(filing(FACTS + "<in-capmkt:IsCompanyReportingMultisegmentOrSingleSegment contextRef=\"OneD\">Single segment</in-capmkt:IsCompanyReportingMultisegmentOrSingleSegment>")).isEmpty());
		assertTrue(NseXbrlParser.segments(HEAD + CONTEXTS + "</xbrli:xbrl>").isEmpty());
		assertThrows(IllegalArgumentException.class, () -> NseXbrlParser.segments("<html>Access Denied</html>"));
	}

	@Test
	void thePledgeDeclarationOfAShareholdingFilingIsReadAsFiledAndAnyPledgeFigureIsKept() {
		String no = filing("<in-bse-shp:WhetherAnySharesHeldByPromotersAreEncumberedUnderPledged contextRef=\"OneI\">false</in-bse-shp:WhetherAnySharesHeldByPromotersAreEncumberedUnderPledged>"
				+ "<in-bse-shp:WhetherAnySharesHeldByPromotersAreEncumberedUnderPledgedForPromoterAndPromoterGroup contextRef=\"OneI\">false</in-bse-shp:WhetherAnySharesHeldByPromotersAreEncumberedUnderPledgedForPromoterAndPromoterGroup>");
		assertEquals(Boolean.FALSE, NseXbrlParser.pledge(no).pledged());
		assertTrue(NseXbrlParser.pledge(no).figures().isEmpty());

		String yes = filing("<in-bse-shp:WhetherAnySharesHeldByPromotersAreEncumberedUnderPledged contextRef=\"OneI\">true</in-bse-shp:WhetherAnySharesHeldByPromotersAreEncumberedUnderPledged>"
				+ "<in-bse-shp:PercentageOfSharesPledgedAsAPercentageOfTotalShares contextRef=\"OneI\" unitRef=\"pure\">0.1234</in-bse-shp:PercentageOfSharesPledgedAsAPercentageOfTotalShares>");
		assertEquals(Boolean.TRUE, NseXbrlParser.pledge(yes).pledged());
		assertEquals(new BigDecimal("0.1234"), NseXbrlParser.pledge(yes).figures().get("PercentageOfSharesPledgedAsAPercentageOfTotalShares@OneI"));

		assertNull(NseXbrlParser.pledge(filing("<in-capmkt:Other contextRef=\"OneD\">5</in-capmkt:Other>")).pledged(), "a filing that says nothing about pledges");
	}

	@Test
	void aLifeInsurersFilingGivesItsProfitItsEarningsPerShareAndItsIsin() {
		String facts = "<in-capmkt:Income contextRef=\"OneD\" unitRef=\"INR\">117426500000</in-capmkt:Income>"
				+ "<in-capmkt:ProfitLossBeforeTax contextRef=\"OneD\" unitRef=\"INR\">4353200000</in-capmkt:ProfitLossBeforeTax>"
				+ "<in-capmkt:ProfitLossAfterTaxAndExtraordinaryItems contextRef=\"OneD\" unitRef=\"INR\">3742200000</in-capmkt:ProfitLossAfterTaxAndExtraordinaryItems>"
				+ "<in-capmkt:BasicAndDilutedEPSBeforeExtraordinaryItemsNetOfTaxExpenseForThePeriodNotToBeAnnualized contextRef=\"OneD\" unitRef=\"INRPerShare\">2.58</in-capmkt:BasicAndDilutedEPSBeforeExtraordinaryItemsNetOfTaxExpenseForThePeriodNotToBeAnnualized>"
				+ "<in-capmkt:BasicAndDilutedEPSAfterExtraordinaryItemsNetOfTaxExpenseForThePeriodNotToBeAnnualized contextRef=\"OneD\" unitRef=\"INRPerShare\">2.57</in-capmkt:BasicAndDilutedEPSAfterExtraordinaryItemsNetOfTaxExpenseForThePeriodNotToBeAnnualized>"
				+ "<in-capmkt:Symbol contextRef=\"OneD\">ICICIPRULI</in-capmkt:Symbol><in-capmkt:ISIN contextRef=\"OneD\">ine726g01019</in-capmkt:ISIN>";

		NseXbrlParser.Statement statement = NseXbrlParser.parse(filing(facts));

		assertEquals(0, new BigDecimal("2.57").compareTo(statement.figures().get("eps").value()), "the figure after extraordinary items comes first");
		assertEquals(0, new BigDecimal("4353200000").compareTo(statement.figures().get("profit_before_tax").value()));
		assertEquals(0, new BigDecimal("3742200000").compareTo(statement.figures().get("net_profit").value()));
		assertEquals("INE726G01019", NseXbrlParser.isin(filing(facts)));
		assertEquals(null, NseXbrlParser.isin(filing(FACTS)), "a filing without an ISIN names none");
	}
}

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
			+ "xmlns:xbrldi=\"http://xbrl.org/2006/xbrldi\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">";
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
}

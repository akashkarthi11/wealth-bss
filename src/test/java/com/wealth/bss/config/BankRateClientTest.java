package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.BankRateClient.Published;
import com.wealth.bss.config.BankRateClient.Source;
import com.wealth.bss.nexus.service.IfApiUsageService;

class BankRateClientTest {

	// As HDFC Bank's page carries it on 2026-12-04: the table sits inside the page escaped twice.
	private static final String HDFC = "<div data-label=' From June 24 th , 2025, the Savings Account Interest Rate has been revised as follows: &lt;table&gt;&lt;tbody&gt;&lt;tr&gt;"
			+ "&lt;td&gt;Savings Account Balance&lt;/td&gt; &lt;td&gt;Interest Rate p.a&lt;/td&gt;&lt;/tr&gt;&lt;tr&gt;&lt;td&gt;Across All Account Balances&amp;nbsp; &amp;nbsp;&amp;nbsp;&lt;/td&gt; "
			+ "&lt;td&gt;2.50%&lt;/td&gt; &lt;/tr&gt;&lt;/tbody&gt;&lt;/table&gt; &lt;p&gt;Note: Savings Bank Account interest will be calculated on the daily balances maintained in your account.'></div>";
	// As slice's help page carries it on 2026-12-04.
	private static final String SLICE = "<html><head><meta name=\"description\" content=\" The slice savings account is designed for anyone seeking for simple and transparent banking. "
			+ "You earn interest at 100% of the RBI repo rate, currently 6%, with daily interest payouts so your money grows from the moment you deposit.   There is no ...\" /></head></html>";

	// As ICICI Bank's page carries it on 2026-12-04.
	private static final String ICICI = "<p>This daily balance is the sum of all deposits minus withdrawals made during the day. ICICI Bank currently offers a 2.5% per annum interest rate on all balances. "
			+ "Interest is credited every quarter, at the end of March, June, September and December.</p>";

	private static Source source(String bank) {
		return BankRateClient.SOURCES.stream().filter(s -> s.bank().equals(bank)).findFirst().orElseThrow();
	}

	@Test
	void hdfcsRateIsReadFromItsTableEscapedTwiceWithTheWordsAroundItAsEvidence() {
		Published read = BankRateClient.parse(source("HDFC Bank"), HDFC);
		assertEquals(new BigDecimal("0.02500000"), read.annualRate());
		assertEquals("quarterly", read.creditFrequency());
		assertEquals("https://www.hdfc.bank.in/savings-account/savings-interest-rate", read.url());
		assertTrue(read.evidence().contains("Across All Account Balances 2.50%"), read.evidence());
		assertTrue(read.evidence().length() <= 260);
	}

	@Test
	void slicesRateIsTheRepoRateItsPageNames() {
		Published read = BankRateClient.parse(source("Slice"), SLICE);
		assertEquals(new BigDecimal("0.06000000"), read.annualRate());
		assertEquals("daily", read.creditFrequency());
		assertTrue(read.evidence().contains("100% of the RBI repo rate, currently 6%"), read.evidence());
		assertEquals(new BigDecimal("0.05250000"), BankRateClient.parse(source("Slice"), SLICE.replace("currently 6%", "currently 5.25 %")).annualRate());
	}

	@Test
	void iciciRateIsReadFromTheSentenceOnItsPage() {
		Published read = BankRateClient.parse(source("ICICI Bank"), ICICI);
		assertEquals(new BigDecimal("0.02500000"), read.annualRate());
		assertEquals("quarterly", read.creditFrequency());
		assertTrue(read.evidence().contains("ICICI Bank currently offers a 2.5% per annum interest rate on all balances"), read.evidence());
	}

	@Test
	void aPageThatNoLongerSaysItOrSaysAFigureThatIsNoSavingsRateGivesNothing() {
		assertEquals("The rate page no longer states the rate in the words expected",
				assertThrows(IllegalStateException.class, () -> BankRateClient.parse(source("HDFC Bank"), "<html>We have redesigned our site. Rates are 2.50%.</html>")).getMessage());
		assertEquals("The figure on the rate page is not a savings rate",
				assertThrows(IllegalStateException.class, () -> BankRateClient.parse(source("HDFC Bank"), HDFC.replace("2.50%", "45%"))).getMessage());
		assertEquals("The figure on the rate page is not a savings rate",
				assertThrows(IllegalStateException.class, () -> BankRateClient.parse(source("HDFC Bank"), HDFC.replace("2.50%", "0%"))).getMessage());
		assertEquals("The rate page is empty or over the size limit", assertThrows(IllegalStateException.class, () -> BankRateClient.parse(source("Slice"), null)).getMessage());
	}

	@Test
	void theWordsOfAPageAreReadWithoutItsTagsEntitiesAndWhiteSpace() {
		assertEquals("Across All Account Balances 2.50% Note: \"daily\" balances & more",
				BankRateClient.plain("<td>Across  All\n\tAccount Balances&amp;nbsp;&nbsp;</td>\r\n<td>2.50%</td> <p>Note: &quot;daily&quot; balances &amp; more</p>"));
	}

	@Test
	void aBankIsReadFromItsOwnPageWhateverTheCaseOfItsNameAndTheCallIsCounted() {
		IfApiUsageService usage = mock(IfApiUsageService.class);
		List<String> asked = new ArrayList<>();
		BankRateClient client = new BankRateClient(usage, url -> {
			asked.add(url);
			return SLICE;
		});

		assertEquals(List.of("HDFC Bank", "Slice", "ICICI Bank"), client.banks());
		assertEquals(new BigDecimal("0.06000000"), client.read(" slice ").annualRate());
		assertEquals(List.of("https://help.slice.bank.in/support/solutions/articles/84000396023-what-is-the-slice-savings-account-"), asked);
		verify(usage).recordExternal(eq("bank-rates"), eq("Slice"), eq(true), anyLong());
	}

	@Test
	void aPublicPageIsConfirmedOnlyWhenEveryWordIsStillThere() {
		IfApiUsageService usage = mock(IfApiUsageService.class);
		BankRateClient client = new BankRateClient(usage, url -> "<td>Upto&nbsp;INR 5 lakh</td>\n<td>3.00%</td><td>Above INR 5 lakh</td><td>5.00%</td>");

		assertEquals(true, client.states("RBL Bank", "https://x", List.of("Upto INR 5 lakh 3.00%", "Above INR 5 lakh 5.00%")));
		assertEquals(false, client.states("RBL Bank", "https://x", List.of("Upto INR 5 lakh 3.00%", "Above INR 5 lakh 6.00%")));
		assertEquals(false, client.states("RBL Bank", "https://x", List.of()));
		BankRateClient empty = new BankRateClient(usage, url -> " ");
		assertThrows(IllegalStateException.class, () -> empty.states("RBL Bank", "https://x", List.of("a")));
	}

	@Test
	void aBankWithoutAPageIsRefusedAndAPageThatCannotBeReadIsCountedAsFailed() {
		IfApiUsageService usage = mock(IfApiUsageService.class);
		BankRateClient client = new BankRateClient(usage, url -> {
			throw new IllegalStateException("The rate page refused the request (HTTP 403)");
		});

		assertEquals("No rate page is known for this bank", assertThrows(IllegalStateException.class, () -> client.read("Bank of India")).getMessage());
		assertEquals("The rate page refused the request (HTTP 403)", assertThrows(IllegalStateException.class, () -> client.read("HDFC Bank")).getMessage());
		verify(usage).recordExternal(eq("bank-rates"), eq("HDFC Bank"), eq(false), anyLong());
	}
}

package com.wealth.bss.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.wealth.bss.nexus.service.IfApiUsageService;
import com.wealth.common.logger.KarthiLogger;

// The savings interest rate a bank publishes on its own public page: no key, read only, one plain request a night for each bank. A bank is here only when its page states the rate in
// words the server can read; every other bank's rate is entered once in wealth_bank_rates. Add a bank by adding its page and the words its figure follows.
@Component
public class BankRateClient {

	private static final KarthiLogger LOGGER = new KarthiLogger(BankRateClient.class);
	private static final String PROVIDER = "bank-rates";
	private static final String AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";
	private static final int SECONDS = 25;
	private static final int MAX_CHARS = 4 * 1024 * 1024;
	// A figure outside this range is not a savings rate: the page changed, and nothing is taken from it.
	private static final BigDecimal MAX_PERCENT = new BigDecimal("15");
	private static final String FIGURE = "([0-9]{1,2}(?:[.][0-9]{1,2})?) ?%";
	private static final int EVIDENCE_BEFORE = 80;
	private static final int EVIDENCE_AFTER = 140;

	// One bank's page: where it is, the words its figure follows, and how often that bank pays the interest in (the page says so).
	public record Source(String bank, String url, Pattern figure, String creditFrequency) {
	}

	// What a page said: the rate as a fraction (2.50% is 0.025) and the words it was read from.
	public record Published(String bank, String url, BigDecimal annualRate, String creditFrequency, String evidence) {
	}

	static final List<Source> SOURCES = List.of(
			new Source("HDFC Bank", "https://www.hdfc.bank.in/savings-account/savings-interest-rate", Pattern.compile("Across All Account Balances " + FIGURE), "quarterly"),
			new Source("Slice", "https://help.slice.bank.in/support/solutions/articles/84000396023-what-is-the-slice-savings-account-",
					Pattern.compile("100% of the RBI repo rate, currently " + FIGURE), "daily"),
			new Source("ICICI Bank", "https://www.icici.bank.in/personal-banking/accounts/savings-account/interest-rates", Pattern.compile("ICICI Bank currently offers a " + FIGURE + " per annum interest rate on all balances"), "quarterly"));

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(SECONDS)).followRedirects(HttpClient.Redirect.NORMAL).build();
	private final IfApiUsageService usage;
	private final UnaryOperator<String> fetch;

	public BankRateClient() {
		this(null);
	}

	@Autowired
	public BankRateClient(IfApiUsageService usage) {
		this.usage = usage;
		this.fetch = this::get;
	}

	BankRateClient(IfApiUsageService usage, UnaryOperator<String> fetch) {
		this.usage = usage;
		this.fetch = fetch;
	}

	// The banks whose page is read.
	public List<String> banks() {
		return SOURCES.stream().map(Source::bank).toList();
	}

	// The rate on the bank's page now. IllegalStateException when the bank has no page here, the page cannot be read, or it no longer states the figure in the words expected.
	public Published read(String bank) {
		Source source = SOURCES.stream().filter(s -> s.bank().equalsIgnoreCase(bank == null ? "" : bank.trim())).findFirst()
				.orElseThrow(() -> new IllegalStateException("No rate page is known for this bank"));
		long started = System.nanoTime();
		boolean worked = false;
		try {
			Published published = parse(source, fetch.apply(source.url()));
			worked = true;
			return published;
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, source.bank(), worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	// Whether a bank's page still says every one of these words. IllegalStateException when the page cannot be read.
	public boolean states(String bank, String url, List<String> words) {
		long started = System.nanoTime();
		boolean worked = false;
		try {
			String html = fetch.apply(url);
			if (html == null || html.isBlank() || html.length() > MAX_CHARS) {
				throw new IllegalStateException("The rate page is empty or over the size limit");
			}
			worked = true;
			String text = plain(html);
			return !words.isEmpty() && words.stream().allMatch(text::contains);
		} finally {
			if (usage != null) {
				usage.recordExternal(PROVIDER, bank, worked, (System.nanoTime() - started) / 1_000_000L);
			}
		}
	}

	static Published parse(Source source, String html) {
		if (html == null || html.length() > MAX_CHARS) {
			throw new IllegalStateException("The rate page is empty or over the size limit");
		}
		// first the words a reader sees; then the page with its tags kept, because a page may state its rate only inside one (a description attribute)
		String text = plain(html);
		Matcher found = source.figure().matcher(text);
		if (!found.find()) {
			text = oneSpaced(unescape(unescape(html)));
			found = source.figure().matcher(text);
			if (!found.find()) {
				throw new IllegalStateException("The rate page no longer states the rate in the words expected");
			}
		}
		BigDecimal percent = new BigDecimal(found.group(1));
		if (percent.signum() <= 0 || percent.compareTo(MAX_PERCENT) > 0) {
			throw new IllegalStateException("The figure on the rate page is not a savings rate");
		}
		String evidence = text.substring(Math.max(0, found.start() - EVIDENCE_BEFORE), Math.min(text.length(), found.end() + EVIDENCE_AFTER)).trim();
		return new Published(source.bank(), source.url(), percent.movePointLeft(2).setScale(8, RoundingMode.HALF_UP), source.creditFrequency(), evidence);
	}

	// The page as plain words: entities turned back (twice, a page inside a page is escaped twice), tags dropped, every run of white space one space.
	static String plain(String html) {
		return oneSpaced(unescape(unescape(html)).replaceAll("<[^>]*>", " "));
	}

	private static String oneSpaced(String text) {
		StringBuilder out = new StringBuilder(text.length());
		boolean space = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
				space = true;
			} else {
				if (space && out.length() > 0) {
					out.append(' ');
				}
				space = false;
				out.append(c);
			}
		}
		return out.toString();
	}

	private static String unescape(String text) {
		return text.replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#34;", "\"").replace("&#39;", "'").replace("&amp;", "&");
	}

	private String get(String address) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(SECONDS)).header("User-Agent", AGENT).header("Accept", "text/html,application/xhtml+xml").GET().build();
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				LOGGER.warn("A bank's rate page refused the request: HTTP " + response.statusCode());
				throw new IllegalStateException("The rate page refused the request (HTTP " + response.statusCode() + ")");
			}
			return response.body();
		} catch (IOException e) {
			throw new IllegalStateException("The rate page could not be reached");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("The rate page call was interrupted");
		}
	}
}

package com.wealth.bss.config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

// Reads a filed document (PDF) and keeps the part that says something: the letterhead, addresses, greetings and signatures go, and of what is left the pieces with facts and amounts stay, in their
// own order and their own words. Nothing is summarised or reworded, and no AI is asked.
public final class FilingText {

	public static final int MAX_CHARS = 1500;
	private static final int MAX_PAGES = 10;
	private static final int PIECE_CHARS = 260;
	// under this many letters the document is a scanned picture, not text
	private static final int MIN_LETTERS = 200;

	private static final Pattern LETTER = Pattern.compile("^(?:\\W*|\\d{1,3}|page \\d+.*|date\\b.{0,40}|to,?|dear\\b.*|sirs?\\W*|thank(?:ing)? you.*|yours (?:faithfully|sincerely|truly).*|for .{0,80}\\b(?:limited|ltd)\\W*|encl.*"
			+ "|a?/?s above.*|membership no.*|(?:scrip|symbol|security|stock|company|isin|nse|bse)\\b.{0,24}(?:code|symbol|id|:).{0,60}|.*\\b(?:company secretary|compliance officer|authori[sz]ed signatory|digitally signed)\\b.{0,60}"
			+ "|(?:the )?(?:bse|national stock exchange of india)\\b.{0,20}(?:limited|ltd).{0,12}|(?:the )?(?:manager|listing|corporate relation|dept|department).{0,60})$", Pattern.CASE_INSENSITIVE);
	private static final Pattern ADDRESS = Pattern.compile("jeejeebh?oy|dalal street|exchange plaza|bandra|\\b\\d{3} ?\\d{3}\\W*$|registered office|corporate office|regd\\.? ?off|\\bcin\\b|e-?mail|\\bwww\\.|https?://|\\btel\\b|"
			+ "\\bphone|\\bfax\\b|\\bgstin\\b|\\+91", Pattern.CASE_INSENSITIVE);
	// "Pursuant to Regulation 30 of the ... Regulations, 2015," in front of what the letter is about
	private static final Pattern LEAD_IN = Pattern.compile("\\b(?:(?:this is )?(?:pursuant to|in terms of|in compliance with|in accordance with|disclosure under|intimation under)|ref:?|sub(?:ject)?\\W{0,3}:?)\\b[^.]{0,80}?\\bregulations?\\b.{0,220}?\\b20\\d\\d\\b"
			+ "(?: ?\\([^)]{0,60}\\))?(?:,? as amended[^,.]{0,40})?[\\s,.:–-]*(?:(?:we|this is to|it is|please be)\\b.{0,30}?\\b(?:inform(?:ed)?(?: you)?(?: that)?)\\W)?", Pattern.CASE_INSENSITIVE);
	private static final Pattern FORMAL = Pattern.compile("listing obligations|regulation \\d+|schedule iii|sebi \\(|take (?:the same|the above|this|note)|on (?:your )?records?\\b|hosted on|uploaded (?:on|at)|circular|website|"
			+ "as amended|enclosed|annexure", Pattern.CASE_INSENSITIVE);
	private static final Pattern MONEY = Pattern.compile("₹|\\brs\\b|\\binr\\b|\\busd\\b|\\bcrores?\\b|\\blakhs?\\b|\\bmillion\\b|\\d ?%", Pattern.CASE_INSENSITIVE);
	private static final Pattern FACT = Pattern.compile("\\b(?:rating|rated|reaffirm\\w*|upgrad\\w*|downgrad\\w*|assigned|withdrawn|outlook|stable|negative|positive|order|penalty|demand|tax|appeal\\w*|tribunal|court|acqui\\w*|consideration|stake|"
			+ "shareholding|subsidiary|turnover|merger|demerger|amalgamation|effective|contract|awarded|execut\\w*|completion|auditor|resign\\w*|reason|impact|financial|operations|profit|revenue|dividend|approved|sale|disposal|capacity|"
			+ "default|fraud|insolvency|suspen\\w*)\\b", Pattern.CASE_INSENSITIVE);

	private FilingText() {
	}

	// The passage of a document, or null when it cannot be opened or holds no text.
	public static String read(byte[] pdf) {
		if (pdf == null || pdf.length == 0) {
			return null;
		}
		// worked on in a temporary file, which is deleted on closing, so a large document does not fill the memory
		try (PDDocument document = Loader.loadPDF(pdf, "", null, null, IOUtils.createTempFileOnlyStreamCache())) {
			PDFTextStripper stripper = new PDFTextStripper();
			stripper.setEndPage(MAX_PAGES);
			return passage(stripper.getText(document));
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	static String passage(String raw) {
		if (raw == null || raw.codePoints().filter(Character::isLetter).count() < MIN_LETTERS) {
			return null;
		}
		StringBuilder kept = new StringBuilder();
		Set<String> seen = new HashSet<>();
		for (String each : raw.split("\\R")) {
			String line = each.replaceAll("[\\p{Cntrl}\\s\\u00a0]+", " ").trim();
			// a line met before is a page heading or the letterhead of the next page
			if (line.isEmpty() || LETTER.matcher(line).matches() || ADDRESS.matcher(line).find() || line.length() > 12 && !seen.add(line.toLowerCase(Locale.ROOT))) {
				continue;
			}
			kept.append(line).append(' ');
		}
		String text = LEAD_IN.matcher(kept).replaceAll(" ").replaceAll("\\s+", " ").trim();
		List<String> pieces = pieces(text);
		// a short letter is kept whole but for its formal sentences; of a longer document only what scores
		int least = text.length() <= MAX_CHARS ? 0 : 1;
		List<Integer> order = new ArrayList<>();
		for (int i = 0; i < pieces.size(); i++) {
			order.add(i);
		}
		order.sort(Comparator.comparingInt((Integer i) -> -score(pieces.get(i))).thenComparingInt(i -> i));
		Set<Integer> chosen = new HashSet<>();
		int length = 0;
		for (int i : order) {
			int size = pieces.get(i).length() + 3;
			if (score(pieces.get(i)) >= least && length + size <= MAX_CHARS) {
				chosen.add(i);
				length += size;
			}
		}
		StringBuilder out = new StringBuilder();
		int last = -1;
		for (int i = 0; i < pieces.size(); i++) {
			if (chosen.contains(i)) {
				out.append(out.isEmpty() ? "" : i == last + 1 ? " " : " … ").append(pieces.get(i));
				last = i;
			}
		}
		return out.length() < 40 ? null : out.toString();
	}

	// Whole sentences where there are any, and at most PIECE_CHARS cut between words where a table has none.
	private static List<String> pieces(String text) {
		List<String> pieces = new ArrayList<>();
		for (String sentence : text.split("(?<=[a-z)\"”]{2}[.;]) (?=[A-Z0-9(\"“])")) {
			String rest = sentence.trim();
			while (rest.length() > PIECE_CHARS) {
				int cut = rest.lastIndexOf(' ', PIECE_CHARS);
				cut = cut <= 0 ? PIECE_CHARS : cut;
				pieces.add(rest.substring(0, cut).trim());
				rest = rest.substring(cut).trim();
			}
			if (!rest.isEmpty()) {
				pieces.add(rest);
			}
		}
		return pieces;
	}

	private static int score(String piece) {
		long digits = piece.chars().filter(Character::isDigit).count();
		int facts = (int) Math.min(4, FACT.matcher(piece).results().map(m -> m.group().toLowerCase(Locale.ROOT)).distinct().count());
		return facts + (MONEY.matcher(piece).find() ? 2 : 0) - (FORMAL.matcher(piece).find() ? 3 : 0) - (digits * 10 > piece.length() * 3L ? 4 : 0);
	}
}

package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

class FilingTextTest {

	private static final String LETTER = """
			SAMPLE INDUSTRIES LIMITED
			Registered Office: 1, Sample Road, Pune - 411 001
			CIN: L00000MH1990PLC000000
			National Stock Exchange of India Limited
			Exchange Plaza, Bandra (E), Mumbai - 400 051
			Symbol: SAMPLE
			Dear Sir/Madam,
			Pursuant to Regulation 30 of the SEBI (Listing Obligations and Disclosure Requirements) Regulations, 2015, we wish to inform you that
			the tax authority has dropped the entire demand of Rs. 94.00 crore.
			The show cause notice proceedings are closed with no penalty.
			Kindly take the above information on record.
			Thanking you,
			Yours faithfully,
			For Sample Industries Limited
			Company Secretary and Compliance Officer
			""";

	static byte[] pdf(String text) throws IOException {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			PDPage page = new PDPage();
			document.addPage(page);
			try (PDPageContentStream content = new PDPageContentStream(document, page)) {
				content.beginText();
				content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 8);
				content.setLeading(12);
				content.newLineAtOffset(30, 740);
				for (String line : text.split("\\R")) {
					content.showText(line);
					content.newLine();
				}
				content.endText();
			}
			document.save(out);
			return out.toByteArray();
		}
	}

	@Test
	void theFactsOfALetterAreKeptAndItsAddressesAndFormalWordsAreNot() throws IOException {
		String passage = FilingText.read(pdf(LETTER));
		assertTrue(passage.contains("dropped the entire demand of Rs. 94.00 crore"), passage);
		assertTrue(passage.contains("closed with no penalty"), passage);
		for (String gone : new String[] { "Bandra", "CIN", "Dear", "faithfully", "Compliance Officer", "Listing Obligations", "on record" }) {
			assertFalse(passage.contains(gone), gone + " in: " + passage);
		}
	}

	@Test
	void aLongDocumentIsCutToTheSentencesWithFactsInTheirOwnOrder() {
		String filler = "The meeting began in the usual way and those present greeted one another warmly before sitting down again. ".repeat(60);
		String passage = FilingText.passage("The company acquired a stake for Rs. 500 crore.\n" + filler + "\nThe rating was downgraded to negative outlook by the agency.");
		assertTrue(passage.length() <= FilingText.MAX_CHARS);
		assertTrue(passage.startsWith("The company acquired a stake for Rs. 500 crore."), passage);
		assertTrue(passage.endsWith("The rating was downgraded to negative outlook by the agency."), passage);
		assertTrue(passage.contains(" … "), passage);
	}

	@Test
	void aScannedPictureOrAFileThatIsNoPdfGivesNothing() throws IOException {
		assertNull(FilingText.read(pdf("Page 1")));
		assertNull(FilingText.read("<html>Access denied</html>".getBytes()));
		assertNull(FilingText.read(null));
	}

	@Test
	void onlyFilingsThatCanChangeTheCaseAreWorthReadingAndResultsNever() {
		assertEquals(4, FilingImportance.weight("Credit Rating", "x has informed the Exchange about Credit Rating"));
		assertEquals(4.5, FilingImportance.weight("General Updates", "received a show cause notice"));
		assertEquals(1, FilingImportance.weight("ESOP/ESOS/ESPS", "allotment"));
		assertEquals(0, FilingImportance.weight("Outcome of Board Meeting", "Submission of Financial Results"));
		assertTrue(FilingImportance.weight("Shareholders meeting", "notice") < FilingImportance.WORTH_READING);
	}
}

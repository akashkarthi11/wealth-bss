package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import com.wealth.common.model.dto.jobs.JobResumeSuggestionDto;

class JobResumeReaderTest {

	private static final String TEXT = "Asha Kumar\nSenior Java Developer\nasha@example.com\n\nSummary: 8+ years of experience building Spring Boot services on AWS with Kafka and PostgreSQL.\n"
			+ "Worked 2 years on payments. Also JavaScript.";

	@Test
	void suggestsTitleYearsAndSkills() {
		JobResumeSuggestionDto out = JobResumeReader.suggest(TEXT);
		assertEquals("Senior Java Developer", out.getTargetRole());
		assertEquals(new BigDecimal("8"), out.getExperienceYears());
		assertTrue(out.getSkills().containsAll(java.util.List.of("Java", "Spring Boot", "AWS", "Kafka", "PostgreSQL", "JavaScript")));
		assertFalse(out.getSkills().contains("Go"));
	}

	@Test
	void unknownTitleAndYearsStayEmpty() {
		JobResumeSuggestionDto out = JobResumeReader.suggest("Just some words\nnothing else");
		assertNull(out.getTargetRole());
		assertNull(out.getExperienceYears());
		assertTrue(out.getSkills().isEmpty());
	}

	@Test
	void aFileThatIsNotAPdfIsRefused() {
		assertThrows(IOException.class, () -> JobResumeReader.read("not a pdf".getBytes()));
	}

	@Test
	void readsARealPdf() throws IOException {
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		try (PDDocument doc = new PDDocument()) {
			PDPage page = new PDPage();
			doc.addPage(page);
			try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
				stream.beginText();
				stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
				stream.newLineAtOffset(50, 700);
				stream.showText("Senior Java Developer");
				stream.newLineAtOffset(0, -20);
				stream.showText("6 years with Kafka and Docker");
				stream.endText();
			}
			doc.save(out);
		}
		JobResumeSuggestionDto result = JobResumeReader.read(out.toByteArray());
		assertEquals("Senior Java Developer", result.getTargetRole());
		assertEquals(new BigDecimal("6"), result.getExperienceYears());
		assertTrue(result.getSkills().containsAll(java.util.List.of("Java", "Kafka", "Docker")));
	}
}

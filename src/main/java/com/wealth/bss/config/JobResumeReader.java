package com.wealth.bss.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.model.dto.jobs.JobResumeSuggestionDto;

// Reads a resume PDF in memory and suggests a title, years of experience and skills. Nothing is kept and the text is never logged.
public final class JobResumeReader {

	private static final int TITLE_LINES = 12;
	private static final int TITLE_MAX_LENGTH = 60;
	private static final List<String> TITLE_WORDS = List.of("developer", "engineer", "analyst", "manager", "designer", "consultant", "architect", "tester", "lead", "accountant", "administrator",
			"specialist", "executive", "officer", "scientist", "associate");
	private static final List<String> SKILLS = List.of("Java", "Spring Boot", "Spring", "Hibernate", "Microservices", "REST", "Kafka", "SQL", "PostgreSQL", "MySQL", "Oracle", "MongoDB", "Redis",
			"Python", "JavaScript", "TypeScript", "React", "Angular", "Node.js", "Next.js", "HTML", "CSS", "C#", ".NET", "C++", "Go", "Kotlin", "Android", "iOS", "Swift", "AWS", "Azure", "GCP",
			"Docker", "Kubernetes", "Terraform", "Jenkins", "Git", "CI/CD", "Linux", "Selenium", "Testing", "Agile", "Scrum", "Excel", "Tableau", "Power BI", "Machine Learning", "Data Analysis",
			"Salesforce", "SAP", "Tally", "GST", "Accounting", "Sales", "Marketing", "SEO", "Figma", "Photoshop", "Banking", "Payments");
	private static final Pattern YEARS = Pattern.compile("(\\d{1,2}(?:\\.\\d)?)\\s*\\+?\\s*(?:years|yrs)", Pattern.CASE_INSENSITIVE);

	private JobResumeReader() {
	}

	public static JobResumeSuggestionDto read(byte[] pdf) throws IOException {
		String text;
		try (PDDocument document = Loader.loadPDF(pdf)) {
			PDFTextStripper stripper = new PDFTextStripper();
			stripper.setEndPage(WealthServiceConstants.JOBS_RESUME_PAGES_MAX);
			text = stripper.getText(document);
		}
		return suggest(text);
	}

	static JobResumeSuggestionDto suggest(String text) {
		JobResumeSuggestionDto out = new JobResumeSuggestionDto();
		out.setTargetRole(title(text));
		out.setExperienceYears(years(text));
		out.setSkills(skills(text));
		return out;
	}

	private static String title(String text) {
		String[] lines = text.split("\\R");
		int seen = 0;
		for (String raw : lines) {
			String line = raw.trim();
			if (line.isEmpty()) {
				continue;
			}
			if (++seen > TITLE_LINES) {
				break;
			}
			String lower = line.toLowerCase(Locale.ROOT);
			if (line.length() <= TITLE_MAX_LENGTH && !line.contains("@") && TITLE_WORDS.stream().anyMatch(w -> lower.matches(".*\\b" + w + "\\b.*"))) {
				return line;
			}
		}
		return null;
	}

	private static BigDecimal years(String text) {
		BigDecimal best = null;
		Matcher m = YEARS.matcher(text);
		while (m.find()) {
			BigDecimal value = new BigDecimal(m.group(1));
			if (value.intValue() <= WealthServiceConstants.JOBS_EXPERIENCE_MAX && (best == null || value.compareTo(best) > 0)) {
				best = value;
			}
		}
		return best;
	}

	private static List<String> skills(String text) {
		List<String> found = new ArrayList<>();
		for (String skill : SKILLS) {
			Pattern p = Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(skill) + "(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE);
			if (p.matcher(text).find() && found.size() < WealthServiceConstants.JOBS_SKILLS_MAX) {
				found.add(skill);
			}
		}
		return found;
	}
}

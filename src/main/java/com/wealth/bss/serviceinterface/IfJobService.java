package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;
import com.wealth.common.model.dto.jobs.JobResumeRequestDto;
import com.wealth.common.model.dto.jobs.JobResumeSuggestionDto;
import com.wealth.common.model.dto.jobs.JobSearchDto;

// The signed-in user's Job search answers and the search links built from them. Every call is for the caller's own data.
public interface IfJobService {

	JobSearchDto get();

	// Saves the answers (trimmed, de-duplicated, capped) and returns the new screen. INVALID_REQUEST for a missing title or a value out of range.
	JobSearchDto save(JobProfileDto request);

	// Deletes the caller's answers.
	JobSearchDto clear();

	// Reads the caller's Naukri and LinkedIn alert emails, stores the jobs found (private to the caller) and returns how many mails and jobs there were with the new screen.
	com.wealth.common.model.dto.jobs.JobAlertResultDto fetchAlerts();

	// Hides one collected posting for the caller and returns the new screen. INVALID_REQUEST for a bad id.
	JobSearchDto hide(IdRequestDto request);

	// Reads a resume PDF and returns suggestions; nothing is stored. INVALID_REQUEST for a file that is too big or not a PDF.
	JobResumeSuggestionDto parseResume(JobResumeRequestDto request);
}

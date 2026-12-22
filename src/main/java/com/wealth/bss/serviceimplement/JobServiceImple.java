package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthJobDao;
import com.wealth.bss.config.GmailClient;
import com.wealth.bss.config.JobAlertParser;
import com.wealth.bss.config.JobLinkBuilder;
import com.wealth.bss.config.JobMatchScorer;
import com.wealth.bss.config.JobResumeReader;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfGmailService;
import com.wealth.bss.serviceinterface.IfJobService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.jobs.JobAlertResultDto;
import com.wealth.common.model.dto.jobs.JobFeedPostingDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;
import com.wealth.common.model.dto.jobs.JobResumeRequestDto;
import com.wealth.common.model.dto.jobs.JobResumeSuggestionDto;
import com.wealth.common.model.dto.jobs.JobSearchDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class JobServiceImple implements IfJobService {

	private static final KarthiLogger LOGGER = new KarthiLogger(JobServiceImple.class);

	private final IfWealthJobDao jobDao;
	private final IfGmailService gmailService;

	public JobServiceImple(IfWealthJobDao jobDao, IfGmailService gmailService) {
		this.jobDao = jobDao;
		this.gmailService = gmailService;
	}

	@Override
	public JobSearchDto get() {
		String userId = RequestHeaderUtil.getUserId();
		return view(userId, jobDao.findProfile(userId));
	}

	@Override
	public JobSearchDto save(JobProfileDto request) {
		JobProfileDto clean = clean(request);
		String userId = RequestHeaderUtil.getUserId();
		jobDao.saveProfile(userId, clean);
		return view(userId, clean);
	}

	@Override
	public JobSearchDto clear() {
		String userId = RequestHeaderUtil.getUserId();
		jobDao.deleteProfile(userId);
		jobDao.deleteUserPostings(userId);
		return view(userId, null);
	}

	@Override
	public JobAlertResultDto fetchAlerts() {
		String userId = RequestHeaderUtil.getUserId();
		List<GmailClient.RawMail> mails = gmailService.readJobAlertMails(userId, WealthServiceConstants.JOB_ALERT_MAIL_MAX);
		int jobs = 0;
		for (GmailClient.RawMail mail : mails) {
			for (JobFeedPostingDto posting : JobAlertParser.parse(mail.from(), mail.html(), mail.receivedAt())) {
				posting.setSourceId(userId + ":" + posting.getSourceId());
				jobDao.upsertAlertPosting(userId, posting);
				jobs++;
			}
		}
		JobAlertResultDto out = new JobAlertResultDto();
		out.setMails(mails.size());
		out.setJobs(jobs);
		out.setSearch(view(userId, jobDao.findProfile(userId)));
		return out;
	}

	@Override
	public JobSearchDto hide(IdRequestDto request) {
		String id = request == null ? null : request.getId();
		try {
			id = java.util.UUID.fromString(id).toString();
		} catch (IllegalArgumentException | NullPointerException e) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		jobDao.hidePosting(userId, id);
		return view(userId, jobDao.findProfile(userId));
	}

	@Override
	public JobResumeSuggestionDto parseResume(JobResumeRequestDto request) {
		String encoded = request == null ? null : request.getContentBase64();
		if (encoded == null || encoded.isBlank() || encoded.length() > WealthServiceConstants.JOBS_RESUME_BASE64_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		try {
			return JobResumeReader.read(Base64.getDecoder().decode(encoded.trim()));
		} catch (IllegalArgumentException | IOException e) {
			LOGGER.info("Job resume could not be read");
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
	}

	private JobSearchDto view(String userId, JobProfileDto profile) {
		JobSearchDto out = new JobSearchDto();
		out.setProfile(profile);
		out.setLinks(JobLinkBuilder.build(profile));
		if (profile != null) {
			out.setPostings(JobMatchScorer.rank(profile, jobDao.findPostingsForUser(userId, WealthServiceConstants.JOB_FEED_CANDIDATES_MAX), LocalDate.now(ZoneId.of(WealthServiceConstants.BROKER_ZONE)),
					WealthServiceConstants.JOB_LIST_MIN_SCORE, WealthServiceConstants.JOB_LIST_MAX));
		}
		return out;
	}

	private static JobProfileDto clean(JobProfileDto in) {
		if (in == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		JobProfileDto out = new JobProfileDto();
		out.setTargetRole(text(in.getTargetRole(), WealthServiceConstants.JOBS_ROLE_MAX_LENGTH, true));
		out.setOtherRoles(items(in.getOtherRoles(), WealthServiceConstants.JOBS_OTHER_ROLES_MAX, WealthServiceConstants.JOBS_ROLE_MAX_LENGTH, out.getTargetRole()));
		out.setSkills(items(in.getSkills(), WealthServiceConstants.JOBS_SKILLS_MAX, WealthServiceConstants.JOBS_SKILL_MAX_LENGTH, null));
		out.setLocations(items(in.getLocations(), WealthServiceConstants.JOBS_LOCATIONS_MAX, WealthServiceConstants.JOBS_LOCATION_MAX_LENGTH, null));
		String mode = in.getWorkMode() == null || in.getWorkMode().isBlank() ? WealthServiceConstants.JOBS_WORK_ANY : in.getWorkMode().trim().toLowerCase(Locale.ROOT);
		if (!WealthServiceConstants.JOBS_WORK_MODES.contains(mode)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		out.setWorkMode(mode);
		out.setExperienceYears(range(in.getExperienceYears(), WealthServiceConstants.JOBS_EXPERIENCE_MAX));
		out.setExpectedSalaryLakh(range(in.getExpectedSalaryLakh(), WealthServiceConstants.JOBS_SALARY_LAKH_MAX));
		Integer notice = in.getNoticeDays();
		if (notice != null && (notice < 0 || notice > WealthServiceConstants.JOBS_NOTICE_DAYS_MAX)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		out.setNoticeDays(notice);
		return out;
	}

	private static BigDecimal range(BigDecimal value, int max) {
		if (value != null && (value.signum() < 0 || value.compareTo(BigDecimal.valueOf(max)) > 0)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return value;
	}

	private static String text(String value, int max, boolean required) {
		String trimmed = value == null ? "" : value.trim().replaceAll("\\s+", " ");
		if ((required && trimmed.isEmpty()) || trimmed.length() > max) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return trimmed;
	}

	// Trimmed, blanks and repeats dropped; more than the cap is refused. A value equal to "skip" is left out (the main title is not repeated).
	private static List<String> items(List<String> values, int cap, int maxLength, String skip) {
		List<String> out = new ArrayList<>();
		if (values == null) {
			return out;
		}
		for (String raw : values) {
			String item = text(raw, maxLength, false);
			boolean repeat = item.isEmpty() || out.stream().anyMatch(o -> o.equalsIgnoreCase(item)) || (skip != null && skip.equalsIgnoreCase(item));
			if (!repeat) {
				out.add(item);
			}
		}
		if (out.size() > cap) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return out;
	}
}

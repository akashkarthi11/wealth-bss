package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthJobDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfJobFeedService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.jobs.JobFeedBatchDto;
import com.wealth.common.model.dto.jobs.JobFeedPostingDto;
import com.wealth.common.model.dto.jobs.JobFeedTargetDto;
import com.wealth.common.model.dto.jobs.JobProfileDto;

@Service
public class JobFeedServiceImple implements IfJobFeedService {

	private static final KarthiLogger LOGGER = new KarthiLogger(JobFeedServiceImple.class);

	private final IfWealthJobDao jobDao;
	private final String serviceKey;

	public JobFeedServiceImple(IfWealthJobDao jobDao, @Value("${WEALTH_SERVICE_KEY:}") String serviceKey) {
		this.jobDao = jobDao;
		this.serviceKey = serviceKey == null ? "" : serviceKey;
	}

	@Override
	public List<JobFeedTargetDto> targets(String presentedKey) {
		checkKey(presentedKey);
		Map<String, JobFeedTargetDto> distinct = new LinkedHashMap<>();
		for (JobProfileDto p : jobDao.findAllTargets()) {
			List<String> titles = new ArrayList<>();
			titles.add(p.getTargetRole());
			titles.addAll(p.getOtherRoles());
			List<String> places = p.getLocations().isEmpty() ? List.of("") : p.getLocations();
			for (String title : titles) {
				for (String place : places) {
					JobFeedTargetDto t = new JobFeedTargetDto();
					t.setWhat(title);
					t.setPlace(place);
					distinct.putIfAbsent(title.toLowerCase(Locale.ROOT) + "|" + place.toLowerCase(Locale.ROOT), t);
				}
			}
		}
		List<JobFeedTargetDto> all = new ArrayList<>(distinct.values());
		return all.size() > WealthServiceConstants.JOB_FEED_TARGETS_MAX ? new ArrayList<>(all.subList(0, WealthServiceConstants.JOB_FEED_TARGETS_MAX)) : all;
	}

	@Override
	public int ingest(String presentedKey, JobFeedBatchDto batch) {
		checkKey(presentedKey);
		if (batch == null || blank(batch.getWhat()) || batch.getWhat().length() > WealthServiceConstants.JOB_FEED_TEXT_MAX_LENGTH || batch.getPostings() == null
				|| batch.getPostings().size() > WealthServiceConstants.JOB_FEED_POSTINGS_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String what = batch.getWhat().trim();
		String place = cut(batch.getPlace() == null ? "" : batch.getPlace().trim(), WealthServiceConstants.JOB_FEED_TEXT_MAX_LENGTH);
		int stored = 0;
		for (JobFeedPostingDto raw : batch.getPostings()) {
			JobFeedPostingDto clean = clean(raw);
			if (clean != null) {
				jobDao.upsertPosting(what, place, clean);
				stored++;
			}
		}
		jobDao.pruneOldPostings();
		LOGGER.info("Job feed stored " + stored + " of " + batch.getPostings().size() + " postings");
		return stored;
	}

	// A posting without an id, a title or an https address is dropped; text is stripped of tags and cut to size.
	private static JobFeedPostingDto clean(JobFeedPostingDto in) {
		if (in == null || blank(in.getSourceId()) || blank(in.getTitle()) || blank(in.getUrl()) || !in.getUrl().startsWith("https://") || in.getUrl().length() > WealthServiceConstants.JOB_FEED_URL_MAX_LENGTH
				|| in.getSourceId().length() > WealthServiceConstants.JOB_FEED_TEXT_MAX_LENGTH) {
			return null;
		}
		JobFeedPostingDto out = new JobFeedPostingDto();
		out.setSourceId(in.getSourceId().trim());
		out.setTitle(text(in.getTitle(), WealthServiceConstants.JOB_FEED_TITLE_MAX_LENGTH));
		out.setCompany(text(in.getCompany(), WealthServiceConstants.JOB_FEED_TEXT_MAX_LENGTH));
		out.setLocation(text(in.getLocation(), WealthServiceConstants.JOB_FEED_TEXT_MAX_LENGTH));
		out.setDescription(text(in.getDescription(), WealthServiceConstants.JOB_FEED_DESCRIPTION_MAX_LENGTH));
		out.setUrl(in.getUrl().trim());
		try {
			out.setPostedOn(blank(in.getPostedOn()) ? null : LocalDate.parse(in.getPostedOn().substring(0, Math.min(10, in.getPostedOn().length()))).toString());
		} catch (DateTimeParseException e) {
			out.setPostedOn(null);
		}
		return out.getTitle().isEmpty() ? null : out;
	}

	private static String text(String value, int max) {
		return value == null ? "" : cut(value.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim(), max);
	}

	private static String cut(String value, int max) {
		return value.length() > max ? value.substring(0, max) : value;
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
	}

	private void checkKey(String presentedKey) {
		if (serviceKey.isEmpty() || presentedKey == null || !MessageDigest.isEqual(serviceKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
			throw new KarthiException(BaseError.SERVICE_KEY_REJECTED);
		}
	}
}

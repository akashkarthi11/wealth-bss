package com.wealth.bss.common.model.dao;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.wealth.common.model.dto.videoideas.VideoIdeaDto;

// Video ideas and the runs that gather them.
public interface IfWealthVideoIdeaDao {

	// The newest run; null when there was none.
	record Run(String status, int headlines, int kept, String note, Instant startedAt) {
	}

	// A day's runs: good = worked or going, failed, and when the newest started (null when none).
	record DayRuns(int good, int failed, Instant lastAt) {
	}

	// Ideas waiting or under way, then those decided or found since `since`; at most `limit`.
	List<VideoIdeaDto> findIdeas(LocalDate since, int limit);

	// One idea, or null.
	VideoIdeaDto findIdea(String id);

	// Titles found since `since`, at most `limit`.
	List<String> findCoveredTitles(LocalDate since, int limit);

	// Saves a new idea as proposed; idea.sources and idea.trend (may be null) are stored as JSON.
	void insertIdea(VideoIdeaDto idea, LocalDate foundOn);

	// Saves the owner's own idea as approved, with its planned day (null = none yet).
	void insertOwnIdea(String title, String angle, String format, LocalDate foundOn, LocalDate plannedOn);

	// Gathered ideas still proposed and found before `before` become expired.
	void expireIdeas(LocalDate before);

	// Moves an idea from one status to another with its planned day (null clears it); false when its status had changed.
	boolean decide(String id, String from, String to, LocalDate plannedOn);

	// The planned days, from `from` on, of ideas approved or built.
	List<LocalDate> findPlannedDays(LocalDate from);

	// Starts a run for the day; its id, or null when one is going.
	String startRun(LocalDate day);

	// Ends a run that is going: done or failed, with what it found.
	void finishRun(String id, String status, int headlines, int kept, String note);

	// Runs still going after `seconds` are marked failed with the note.
	void expireRuns(int seconds, String note);

	Run findLastRun();

	DayRuns countRunsOn(LocalDate day);
}

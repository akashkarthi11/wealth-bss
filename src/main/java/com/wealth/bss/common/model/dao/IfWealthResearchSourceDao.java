package com.wealth.bss.common.model.dao;

import java.sql.Timestamp;
import java.util.List;

import com.wealth.bss.common.model.entity.WealthAnnouncementSummaryEntity;
import com.wealth.bss.common.model.entity.WealthResearchSourceEntity;

public interface IfWealthResearchSourceDao {

	// Saves evidence shared by every run (no run id), one per ticker and address: a second save of the same address updates it. actor is "owner" or "cron". Returns the id.
	String saveShared(String actor, WealthResearchSourceEntity source);

	// true when shared evidence with this ticker and address is already stored.
	boolean existsShared(String ticker, String url);

	// The newest stored financial statement filed with NSE for each ticker (the latest reporting period), by ticker.
	List<WealthResearchSourceEntity> findLatestStatements();

	// When the newest NSE announcement or news item stored for the ticker was filed; null when none is stored.
	Timestamp findLatestAnnouncementAt(String ticker);

	// The shared evidence of a ticker for the AI pack: the newest 8 of each source type (newest published first), figures and all.
	List<WealthResearchSourceEntity> findPackSources(String ticker);

	// The newest stored technical-indicator row of each ticker (the figures are in its evidence JSON).
	List<WealthResearchSourceEntity> findLatestTechnicals();

	// The announcements of a ticker filed in the last days given, newest first, at most 60.
	List<WealthResearchSourceEntity> findRecentAnnouncements(String ticker, int days);

	// Adds these fields (a JSON object) to the evidence of one shared source; the fields already there stay.
	void addToEvidence(String actor, String id, String json);

	// Per ticker: how many NSE announcements and news items are stored, and the newest one's time and category.
	List<WealthAnnouncementSummaryEntity> findAnnouncementSummaries();
}

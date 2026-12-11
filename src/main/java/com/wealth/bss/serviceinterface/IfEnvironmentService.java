package com.wealth.bss.serviceinterface;

import com.wealth.common.model.dto.admin.ConnectionDto;
import com.wealth.common.model.dto.admin.ConnectionRequestDto;
import com.wealth.common.model.dto.admin.KafkaClusterRequestDto;
import com.wealth.common.model.dto.admin.KafkaClustersDto;
import com.wealth.common.model.dto.admin.KafkaPurposeRequestDto;
import com.wealth.common.model.dto.admin.DatabaseCopyJobSettingsDto;
import com.wealth.common.model.dto.admin.DiscoveryJobSettingsDto;
import com.wealth.common.model.dto.admin.EvidenceJobSettingsDto;
import com.wealth.common.model.dto.admin.AllJobsSwitchDto;
import com.wealth.common.model.dto.admin.InterestJobSettingsDto;
import com.wealth.common.model.dto.admin.ResearchJobSettingsDto;
import com.wealth.common.model.dto.admin.GmailJobSettingsDto;
import com.wealth.common.model.dto.admin.JobSettingsDto;

// Environment settings an admin can see and change: where Redis and Kafka are. Admin only. A change is used at once, is saved only when the
// new address answers, and returns to the deployed one on restart. Passwords and other credentials stay in the server environment, never shown.
public interface IfEnvironmentService {

	ConnectionDto redisGet();

	// request.url holds host:port.
	ConnectionDto redisUpdate(ConnectionRequestDto request);

	ConnectionDto redisReset();

	// The Active / Inactive switch (request.enabled). Inactive: the cache, the login limits and the sync lock skip Redis. Kept in memory.
	ConnectionDto redisActive(ConnectionRequestDto request);

	ConnectionDto kafkaGet();

	// request.url holds one host:port or a comma-separated list of them.
	ConnectionDto kafkaUpdate(ConnectionRequestDto request);

	ConnectionDto kafkaReset();

	// The extra Kafka clusters and the purpose table (admin only). A cluster is checked (UP) before it is saved; an empty password keeps the saved one.
	KafkaClustersDto kafkaClustersGet();

	KafkaClustersDto kafkaClusterSave(KafkaClusterRequestDto request);

	KafkaClustersDto kafkaClusterDelete(KafkaClusterRequestDto request);

	KafkaClustersDto kafkaPurposeSet(KafkaPurposeRequestDto request);

	// The Active / Inactive switch (request.enabled). Inactive: the BSS does not connect to Kafka. Kept in memory.
	ConnectionDto kafkaActive(ConnectionRequestDto request);

	// request.refreshSeconds, 5 to 60 (REFRESH_TIME_INVALID otherwise): after this age a cached read is stale and is refreshed. Kept in memory.
	ConnectionDto kafkaRefreshTime(ConnectionRequestDto request);

	// request.url holds host:port; the database name and options stay as deployed.
	ConnectionDto postgresGet();

	// The standby database, read only: its address, whether it answers, and (customised) whether the BSS is serving from it now.
	ConnectionDto postgresStandbyGet();

	// Switch the main database on or off; off serves from the standby, read only.
	ConnectionDto postgresActive(ConnectionRequestDto request);

	// Switch the standby on or off; off stops the copy into it and the automatic fallback.
	ConnectionDto postgresStandbyActive(ConnectionRequestDto request);

	ConnectionDto postgresUpdate(ConnectionRequestDto request);

	ConnectionDto postgresReset();

	// The Angel One fetch job settings (admin only): on or off, the default interval, the intervals a user may pick (from 1, 5, 10, 15, 30, 60) and the holiday guard.
	// Saved to wealth_settings first, then used at once, and kept after a restart. INVALID_REQUEST for a set that is not usable.
	JobSettingsDto jobsGet();

	JobSettingsDto jobsUpdate(JobSettingsDto request);

	// Back to the deployed settings.
	JobSettingsDto jobsReset();

	// The Gmail timed read settings (admin only): on or off, the default interval and the intervals a user may pick (from 5, 15, 30, 60). Saved to wealth_settings first, then used at once.
	// INVALID_REQUEST for a set that is not usable.
	GmailJobSettingsDto gmailJobsGet();

	GmailJobSettingsDto gmailJobsUpdate(GmailJobSettingsDto request);

	GmailJobSettingsDto gmailJobsReset();

	// The daily stock evidence job settings (admin only): on or off and the start time, IST, between 16:00 and 23:59. Saved to wealth_settings first, then used at once. The answer also carries
	// how the last run ended (read only). INVALID_REQUEST for a time outside those hours.
	EvidenceJobSettingsDto evidenceJobGet();

	EvidenceJobSettingsDto evidenceJobUpdate(EvidenceJobSettingsDto request);

	EvidenceJobSettingsDto evidenceJobReset();

	// The nightly interest job settings (admin only): on or off and the start time, IST, any time of the day. Saved to wealth_settings first, then used at once. The answer also carries how the last
	// run ended (read only). INVALID_REQUEST for a time that is not a time of day.
	// The overall jobs switch (admin only): off stops every job from starting anything; each job keeps its own switch. Saved to wealth_settings first, then used at once.
	AllJobsSwitchDto allJobsGet();

	AllJobsSwitchDto allJobsUpdate(AllJobsSwitchDto request);

	InterestJobSettingsDto interestJobGet();

	InterestJobSettingsDto interestJobUpdate(InterestJobSettingsDto request);

	InterestJobSettingsDto interestJobReset();

	// Admin: the news research job's settings (on or off and how often, in hours) and how its last run ended.
	ResearchJobSettingsDto researchJobGet();

	// Admin: saves the news research job's settings (an interval of 1 to 24 hours) and uses them at once.
	ResearchJobSettingsDto researchJobUpdate(ResearchJobSettingsDto request);

	// Admin: back to the deployed news research settings.
	ResearchJobSettingsDto researchJobReset();

	// Admin: AI Discover's daily debate cap, so the search does not use up the AI model the held shares also need.
	DiscoveryJobSettingsDto discoveryJobGet();

	// Admin: saves AI Discover's daily debate cap (1 to 300) and uses it at once.
	DiscoveryJobSettingsDto discoveryJobUpdate(DiscoveryJobSettingsDto request);

	// Admin: back to the deployed debate cap.
	DiscoveryJobSettingsDto discoveryJobReset();

	// Admin: the BFF database copy job cron (blank means the BFF env cron is used). INVALID_REQUEST for a text that is not a six-field cron.
	DatabaseCopyJobSettingsDto databaseCopyJobGet();

	DatabaseCopyJobSettingsDto databaseCopyJobUpdate(DatabaseCopyJobSettingsDto request);

	DatabaseCopyJobSettingsDto databaseCopyJobReset();

	// Admin: saves the address a service uses (request.key ui_to_bff or bff_to_bss, request.url the address) in wealth_settings.
	ConnectionDto addressSave(ConnectionRequestDto request);

	// The sign-up access code (admin only). Get: status saved, closed or deployed; passwordSet says whether sign-up has a code to match. Never returns the code.
	ConnectionDto signupGet();

	// request.password is the new code (at least 10 characters), saved encrypted and used at once.
	ConnectionDto signupUpdate(ConnectionRequestDto request);

	// Closes sign-up: no code is accepted until a new one is saved or the setting is reset.
	ConnectionDto signupClose();

	// Back to the server's WEALTH_ACCESS_KEY.
	ConnectionDto signupReset();

	// A service picking its address when it boots (request.key, request.url = its deployed address): the saved one, or the deployed one saved now.
	// The caller proves itself with the shared service key instead of a user token.
	ConnectionDto pickAddress(String serviceKey, ConnectionRequestDto request);
}

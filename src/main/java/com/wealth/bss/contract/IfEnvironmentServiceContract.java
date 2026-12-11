package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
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

// Admin only. Not public: the interceptor needs a valid token, and the service checks the role.
@RequestMapping(WealthServiceConstants.ENVIRONMENT_BASE)
public interface IfEnvironmentServiceContract {

	@PostMapping(WealthServiceConstants.ENV_REDIS_GET)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> redisGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_REDIS_UPDATE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> redisUpdate(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_REDIS_RESET)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> redisReset() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_REDIS_ACTIVE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> redisActive(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_KAFKA_ACTIVE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaActive(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_KAFKA_REFRESH)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaRefreshTime(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_KAFKA_GET)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_KAFKA_UPDATE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaUpdate(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_KAFKA_RESET)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaReset() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_KAFKA_CLUSTERS_GET)
	ResponseEntity<ApiResponse<KafkaClustersDto, Void>> kafkaClustersGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_KAFKA_CLUSTER_SAVE)
	ResponseEntity<ApiResponse<KafkaClustersDto, Void>> kafkaClusterSave(@RequestBody KafkaClusterRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_KAFKA_CLUSTER_DELETE)
	ResponseEntity<ApiResponse<KafkaClustersDto, Void>> kafkaClusterDelete(@RequestBody KafkaClusterRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_KAFKA_PURPOSE_SET)
	ResponseEntity<ApiResponse<KafkaClustersDto, Void>> kafkaPurposeSet(@RequestBody KafkaPurposeRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_POSTGRES_GET)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_POSTGRES_UPDATE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresUpdate(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_POSTGRES_RESET)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresReset() throws KarthiException;

	// The standby database (read only), shown next to the main one.
	@PostMapping(WealthServiceConstants.ENV_POSTGRES_STANDBY_GET)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresStandbyGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_POSTGRES_ACTIVE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresActive(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_POSTGRES_STANDBY_ACTIVE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresStandbyActive(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_ADDRESS_SAVE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> addressSave(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_JOBS_GET)
	ResponseEntity<ApiResponse<JobSettingsDto, Void>> jobsGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_JOBS_UPDATE)
	ResponseEntity<ApiResponse<JobSettingsDto, Void>> jobsUpdate(@RequestBody JobSettingsDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_JOBS_RESET)
	ResponseEntity<ApiResponse<JobSettingsDto, Void>> jobsReset() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_EVIDENCE_JOBS_GET)
	ResponseEntity<ApiResponse<EvidenceJobSettingsDto, Void>> evidenceJobGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_EVIDENCE_JOBS_UPDATE)
	ResponseEntity<ApiResponse<EvidenceJobSettingsDto, Void>> evidenceJobUpdate(@RequestBody EvidenceJobSettingsDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_EVIDENCE_JOBS_RESET)
	ResponseEntity<ApiResponse<EvidenceJobSettingsDto, Void>> evidenceJobReset() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_ALL_JOBS_GET)
	ResponseEntity<ApiResponse<AllJobsSwitchDto, Void>> allJobsGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_ALL_JOBS_UPDATE)
	ResponseEntity<ApiResponse<AllJobsSwitchDto, Void>> allJobsUpdate(@RequestBody AllJobsSwitchDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_INTEREST_JOBS_GET)
	ResponseEntity<ApiResponse<InterestJobSettingsDto, Void>> interestJobGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_INTEREST_JOBS_UPDATE)
	ResponseEntity<ApiResponse<InterestJobSettingsDto, Void>> interestJobUpdate(@RequestBody InterestJobSettingsDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_INTEREST_JOBS_RESET)
	ResponseEntity<ApiResponse<InterestJobSettingsDto, Void>> interestJobReset() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_RESEARCH_JOBS_GET)
	ResponseEntity<ApiResponse<ResearchJobSettingsDto, Void>> researchJobGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_RESEARCH_JOBS_UPDATE)
	ResponseEntity<ApiResponse<ResearchJobSettingsDto, Void>> researchJobUpdate(@RequestBody ResearchJobSettingsDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_RESEARCH_JOBS_RESET)
	ResponseEntity<ApiResponse<ResearchJobSettingsDto, Void>> researchJobReset() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_DISCOVERY_JOBS_GET)
	ResponseEntity<ApiResponse<DiscoveryJobSettingsDto, Void>> discoveryJobGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_DISCOVERY_JOBS_UPDATE)
	ResponseEntity<ApiResponse<DiscoveryJobSettingsDto, Void>> discoveryJobUpdate(@RequestBody DiscoveryJobSettingsDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_DISCOVERY_JOBS_RESET)
	ResponseEntity<ApiResponse<DiscoveryJobSettingsDto, Void>> discoveryJobReset() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_DATABASE_COPY_JOBS_GET)
	ResponseEntity<ApiResponse<DatabaseCopyJobSettingsDto, Void>> databaseCopyJobGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_DATABASE_COPY_JOBS_UPDATE)
	ResponseEntity<ApiResponse<DatabaseCopyJobSettingsDto, Void>> databaseCopyJobUpdate(@RequestBody DatabaseCopyJobSettingsDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_DATABASE_COPY_JOBS_RESET)
	ResponseEntity<ApiResponse<DatabaseCopyJobSettingsDto, Void>> databaseCopyJobReset() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_GMAIL_JOBS_GET)
	ResponseEntity<ApiResponse<GmailJobSettingsDto, Void>> gmailJobsGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_GMAIL_JOBS_UPDATE)
	ResponseEntity<ApiResponse<GmailJobSettingsDto, Void>> gmailJobsUpdate(@RequestBody GmailJobSettingsDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_GMAIL_JOBS_RESET)
	ResponseEntity<ApiResponse<GmailJobSettingsDto, Void>> gmailJobsReset() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_SIGNUP_GET)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> signupGet() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_SIGNUP_UPDATE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> signupUpdate(@RequestBody ConnectionRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_SIGNUP_CLOSE)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> signupClose() throws KarthiException;

	@PostMapping(WealthServiceConstants.ENV_SIGNUP_RESET)
	ResponseEntity<ApiResponse<ConnectionDto, Void>> signupReset() throws KarthiException;
}

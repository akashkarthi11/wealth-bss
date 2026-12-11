package com.wealth.bss.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.wealth.bss.contract.IfEnvironmentServiceContract;
import com.wealth.bss.serviceinterface.IfEnvironmentService;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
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

@RestController
public class EnvironmentServiceController implements IfEnvironmentServiceContract {

	private static final KarthiLogger LOGGER = new KarthiLogger(EnvironmentServiceController.class);

	private final IfEnvironmentService environmentService;
	private final ApiResponseTemplate responseTemplate;

	public EnvironmentServiceController(IfEnvironmentService environmentService, ApiResponseTemplate responseTemplate) {
		this.environmentService = environmentService;
		this.responseTemplate = responseTemplate;
	}

	@Override
	public ResponseEntity<ApiResponse<EvidenceJobSettingsDto, Void>> evidenceJobGet() throws KarthiException {
		LOGGER.info("Entering evidenceJobGet");
		return responseTemplate.apires(environmentService.evidenceJobGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<EvidenceJobSettingsDto, Void>> evidenceJobUpdate(EvidenceJobSettingsDto request) throws KarthiException {
		LOGGER.info("Entering evidenceJobUpdate");
		return responseTemplate.apires(environmentService.evidenceJobUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<EvidenceJobSettingsDto, Void>> evidenceJobReset() throws KarthiException {
		LOGGER.info("Entering evidenceJobReset");
		return responseTemplate.apires(environmentService.evidenceJobReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AllJobsSwitchDto, Void>> allJobsGet() throws KarthiException {
		LOGGER.info("Entering allJobsGet");
		return responseTemplate.apires(environmentService.allJobsGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<AllJobsSwitchDto, Void>> allJobsUpdate(AllJobsSwitchDto request) throws KarthiException {
		LOGGER.info("Entering allJobsUpdate");
		return responseTemplate.apires(environmentService.allJobsUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<InterestJobSettingsDto, Void>> interestJobGet() throws KarthiException {
		LOGGER.info("Entering interestJobGet");
		return responseTemplate.apires(environmentService.interestJobGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<InterestJobSettingsDto, Void>> interestJobUpdate(InterestJobSettingsDto request) throws KarthiException {
		LOGGER.info("Entering interestJobUpdate");
		return responseTemplate.apires(environmentService.interestJobUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<InterestJobSettingsDto, Void>> interestJobReset() throws KarthiException {
		LOGGER.info("Entering interestJobReset");
		return responseTemplate.apires(environmentService.interestJobReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ResearchJobSettingsDto, Void>> researchJobGet() throws KarthiException {
		LOGGER.info("Entering researchJobGet");
		return responseTemplate.apires(environmentService.researchJobGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ResearchJobSettingsDto, Void>> researchJobUpdate(ResearchJobSettingsDto request) throws KarthiException {
		LOGGER.info("Entering researchJobUpdate");
		return responseTemplate.apires(environmentService.researchJobUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ResearchJobSettingsDto, Void>> researchJobReset() throws KarthiException {
		LOGGER.info("Entering researchJobReset");
		return responseTemplate.apires(environmentService.researchJobReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<DiscoveryJobSettingsDto, Void>> discoveryJobGet() throws KarthiException {
		LOGGER.info("Entering discoveryJobGet");
		return responseTemplate.apires(environmentService.discoveryJobGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<DiscoveryJobSettingsDto, Void>> discoveryJobUpdate(DiscoveryJobSettingsDto request) throws KarthiException {
		LOGGER.info("Entering discoveryJobUpdate");
		return responseTemplate.apires(environmentService.discoveryJobUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<DiscoveryJobSettingsDto, Void>> discoveryJobReset() throws KarthiException {
		LOGGER.info("Entering discoveryJobReset");
		return responseTemplate.apires(environmentService.discoveryJobReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<DatabaseCopyJobSettingsDto, Void>> databaseCopyJobGet() throws KarthiException {
		LOGGER.info("Entering databaseCopyJobGet");
		return responseTemplate.apires(environmentService.databaseCopyJobGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<DatabaseCopyJobSettingsDto, Void>> databaseCopyJobUpdate(DatabaseCopyJobSettingsDto request) throws KarthiException {
		LOGGER.info("Entering databaseCopyJobUpdate");
		return responseTemplate.apires(environmentService.databaseCopyJobUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<DatabaseCopyJobSettingsDto, Void>> databaseCopyJobReset() throws KarthiException {
		LOGGER.info("Entering databaseCopyJobReset");
		return responseTemplate.apires(environmentService.databaseCopyJobReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<GmailJobSettingsDto, Void>> gmailJobsGet() throws KarthiException {
		LOGGER.info("Entering gmailJobsGet");
		return responseTemplate.apires(environmentService.gmailJobsGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<GmailJobSettingsDto, Void>> gmailJobsUpdate(GmailJobSettingsDto request) throws KarthiException {
		LOGGER.info("Entering gmailJobsUpdate");
		return responseTemplate.apires(environmentService.gmailJobsUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<GmailJobSettingsDto, Void>> gmailJobsReset() throws KarthiException {
		LOGGER.info("Entering gmailJobsReset");
		return responseTemplate.apires(environmentService.gmailJobsReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<JobSettingsDto, Void>> jobsGet() throws KarthiException {
		LOGGER.info("Entering jobsGet");
		return responseTemplate.apires(environmentService.jobsGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<JobSettingsDto, Void>> jobsUpdate(JobSettingsDto request) throws KarthiException {
		LOGGER.info("Entering jobsUpdate");
		return responseTemplate.apires(environmentService.jobsUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<JobSettingsDto, Void>> jobsReset() throws KarthiException {
		LOGGER.info("Entering jobsReset");
		return responseTemplate.apires(environmentService.jobsReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> redisGet() throws KarthiException {
		LOGGER.info("Entering redisGet");
		return responseTemplate.apires(environmentService.redisGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> redisUpdate(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering redisUpdate");
		return responseTemplate.apires(environmentService.redisUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> redisReset() throws KarthiException {
		LOGGER.info("Entering redisReset");
		return responseTemplate.apires(environmentService.redisReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> redisActive(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering redisActive");
		return responseTemplate.apires(environmentService.redisActive(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaRefreshTime(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering kafkaRefreshTime");
		return responseTemplate.apires(environmentService.kafkaRefreshTime(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaActive(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering kafkaActive");
		return responseTemplate.apires(environmentService.kafkaActive(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaGet() throws KarthiException {
		LOGGER.info("Entering kafkaGet");
		return responseTemplate.apires(environmentService.kafkaGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaUpdate(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering kafkaUpdate");
		return responseTemplate.apires(environmentService.kafkaUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> kafkaReset() throws KarthiException {
		LOGGER.info("Entering kafkaReset");
		return responseTemplate.apires(environmentService.kafkaReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<KafkaClustersDto, Void>> kafkaClustersGet() throws KarthiException {
		LOGGER.info("Entering kafkaClustersGet");
		return responseTemplate.apires(environmentService.kafkaClustersGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<KafkaClustersDto, Void>> kafkaClusterSave(KafkaClusterRequestDto request) throws KarthiException {
		LOGGER.info("Entering kafkaClusterSave");
		return responseTemplate.apires(environmentService.kafkaClusterSave(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<KafkaClustersDto, Void>> kafkaClusterDelete(KafkaClusterRequestDto request) throws KarthiException {
		LOGGER.info("Entering kafkaClusterDelete");
		return responseTemplate.apires(environmentService.kafkaClusterDelete(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<KafkaClustersDto, Void>> kafkaPurposeSet(KafkaPurposeRequestDto request) throws KarthiException {
		LOGGER.info("Entering kafkaPurposeSet");
		return responseTemplate.apires(environmentService.kafkaPurposeSet(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresGet() throws KarthiException {
		LOGGER.info("Entering postgresGet");
		return responseTemplate.apires(environmentService.postgresGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresUpdate(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering postgresUpdate");
		return responseTemplate.apires(environmentService.postgresUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresReset() throws KarthiException {
		LOGGER.info("Entering postgresReset");
		return responseTemplate.apires(environmentService.postgresReset(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresStandbyGet() throws KarthiException {
		LOGGER.info("Entering postgresStandbyGet");
		return responseTemplate.apires(environmentService.postgresStandbyGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresActive(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering postgresActive");
		return responseTemplate.apires(environmentService.postgresActive(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> postgresStandbyActive(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering postgresStandbyActive");
		return responseTemplate.apires(environmentService.postgresStandbyActive(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> addressSave(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering addressSave");
		return responseTemplate.apires(environmentService.addressSave(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> signupGet() throws KarthiException {
		LOGGER.info("Entering signupGet");
		return responseTemplate.apires(environmentService.signupGet(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> signupUpdate(ConnectionRequestDto request) throws KarthiException {
		LOGGER.info("Entering signupUpdate");
		return responseTemplate.apires(environmentService.signupUpdate(request), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> signupClose() throws KarthiException {
		LOGGER.info("Entering signupClose");
		return responseTemplate.apires(environmentService.signupClose(), BaseError.Success);
	}

	@Override
	public ResponseEntity<ApiResponse<ConnectionDto, Void>> signupReset() throws KarthiException {
		LOGGER.info("Entering signupReset");
		return responseTemplate.apires(environmentService.signupReset(), BaseError.Success);
	}
}

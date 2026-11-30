package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.advisor.EvidenceDto;
import com.wealth.common.model.dto.advisor.EvidenceRunDto;

// Admin only: the evidence is common to every user, so only an admin collects and reads it (the service checks the role).
@RequestMapping(WealthServiceConstants.EVIDENCE_BASE)
public interface IfStockEvidenceServiceContract {

	@PostMapping(WealthServiceConstants.EVIDENCE_COLLECT)
	ResponseEntity<ApiResponse<EvidenceRunDto, Void>> collect() throws KarthiException;

	@PostMapping(WealthServiceConstants.EVIDENCE_STATUS)
	ResponseEntity<ApiResponse<EvidenceRunDto, Void>> status() throws KarthiException;

	@PostMapping(WealthServiceConstants.EVIDENCE_LIST)
	ResponseEntity<ApiResponse<EvidenceDto, Void>> list() throws KarthiException;
}

package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.JvmCompactDto;
import com.wealth.common.model.dto.admin.JvmStatusDto;

// Admin only. Not public: the interceptor needs a valid token, and the service checks the menu.
@RequestMapping(WealthServiceConstants.JVM_BASE)
public interface IfJvmServiceContract {

	@PostMapping(WealthServiceConstants.JVM_STATUS)
	ResponseEntity<ApiResponse<JvmStatusDto, Void>> status() throws KarthiException;

	@PostMapping(WealthServiceConstants.JVM_COMPACT)
	ResponseEntity<ApiResponse<JvmCompactDto, Void>> compact() throws KarthiException;
}

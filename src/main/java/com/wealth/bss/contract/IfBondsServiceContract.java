package com.wealth.bss.contract;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.common.generic.ApiResponse;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.invest.BondDto;
import com.wealth.common.model.dto.invest.BondListDto;
import com.wealth.common.model.dto.invest.BondLookupDto;
import com.wealth.common.model.dto.invest.BondLookupRequestDto;
import com.wealth.common.model.dto.invest.BondSaveRequestDto;

// Signed-in users. The list is the caller's own bonds; the lookup and the save are for an admin (the service checks).
@RequestMapping(WealthServiceConstants.INVESTMENTS_BASE)
public interface IfBondsServiceContract {

	@PostMapping(WealthServiceConstants.INVESTMENTS_BOND_LIST)
	ResponseEntity<ApiResponse<BondListDto, Void>> bondList() throws KarthiException;

	@PostMapping(WealthServiceConstants.INVESTMENTS_BOND_LOOKUP)
	ResponseEntity<ApiResponse<BondLookupDto, Void>> bondLookup(@RequestBody BondLookupRequestDto request) throws KarthiException;

	@PostMapping(WealthServiceConstants.INVESTMENTS_BOND_SAVE)
	ResponseEntity<ApiResponse<BondDto, Void>> bondSave(@RequestBody BondSaveRequestDto request) throws KarthiException;
}

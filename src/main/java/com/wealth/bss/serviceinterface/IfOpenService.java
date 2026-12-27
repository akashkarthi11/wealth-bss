package com.wealth.bss.serviceinterface;

import java.util.List;

import com.wealth.common.model.dto.open.OpenBankRateDto;
import com.wealth.common.model.dto.open.OpenMenuDto;

// What anyone may read without signing in.
public interface IfOpenService {

	// The menus given to the role blog that are also on the fixed list of public menus, in menu order.
	List<OpenMenuDto> menu();

	// The savings rates banks publish. Refused when the menu is not given to the role blog.
	List<OpenBankRateDto> bankRates();
}

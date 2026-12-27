package com.wealth.bss.serviceimplement;

import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthInterestDao;
import com.wealth.bss.common.model.dao.IfWealthMenuDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthMenuEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfOpenService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.open.OpenBankRateDto;
import com.wealth.common.model.dto.open.OpenMenuDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class OpenServiceImple implements IfOpenService {

	private final IfWealthUserDao userDao;
	private final IfWealthMenuDao menuDao;
	private final IfWealthInterestDao interestDao;
	private final LoginRateLimiter rateLimiter;

	public OpenServiceImple(IfWealthUserDao userDao, IfWealthMenuDao menuDao, IfWealthInterestDao interestDao, LoginRateLimiter rateLimiter) {
		this.userDao = userDao;
		this.menuDao = menuDao;
		this.interestDao = interestDao;
		this.rateLimiter = rateLimiter;
	}

	@Override
	public List<OpenMenuDto> menu() {
		limit();
		return openMenus().stream().map(entry -> {
			OpenMenuDto dto = new OpenMenuDto();
			dto.setKey(entry.getMenuKey());
			dto.setLabel(entry.getLabel());
			dto.setPath(entry.getRoute());
			return dto;
		}).toList();
	}

	@Override
	public List<OpenBankRateDto> bankRates() {
		limit();
		if (openMenus().stream().noneMatch(entry -> WealthServiceConstants.OPEN_MENU_BANK_RATES.equals(entry.getMenuKey()))) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		return interestDao.findOpenPageRates();
	}

	// Three conditions, all needed: on the fixed list, given to the role, and an active menu.
	private List<WealthMenuEntity> openMenus() {
		PaginationDto role = new PaginationDto();
		role.setSearchText(WealthServiceConstants.OPEN_ROLE);
		String csv = userDao.findMenusByRole(role);
		Set<String> given = csv == null ? Set.of() : Set.copyOf(List.of(csv.split(",")));
		return menuDao.findAll().stream().filter(entry -> WealthServiceConstants.OPEN_MENUS.contains(entry.getMenuKey()) && given.contains(entry.getMenuKey()) && entry.isActive()).toList();
	}

	private void limit() {
		if (!rateLimiter.attempt(WealthServiceConstants.OPEN_RATE_KEY + RequestHeaderUtil.getIp(), WealthServiceConstants.OPEN_IP_LIMIT, WealthServiceConstants.OPEN_WINDOW_SECONDS)) {
			throw new KarthiException(BaseError.LINK_RATE_LIMITED);
		}
	}
}

package com.wealth.bss.serviceimplement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.config.EnvironmentSettings;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthUserCredentialEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.common.utils.security.PasswordUtil;
import com.wealth.bss.config.PersonMatcher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfAdminService;
import com.wealth.bss.serviceinterface.IfCustomerUserService;
import com.wealth.bss.serviceinterface.IfGmailService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.assembler.GenericAssembler;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.ThreadLocalDto;
import com.wealth.common.model.dto.admin.UserRemovedDto;
import com.wealth.common.model.dto.customer.AccountDeleteRequestDto;
import com.wealth.common.model.dto.customer.LoginRequestDto;
import com.wealth.common.model.dto.customer.LoginResponseDto;
import com.wealth.common.model.dto.customer.PasswordChangeRequestDto;
import com.wealth.common.model.dto.customer.ProfileSaveRequestDto;
import com.wealth.common.model.dto.customer.PasswordResetRequestDto;
import com.wealth.common.model.dto.customer.RegisterRequestDto;
import com.wealth.common.model.dto.customer.UserDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;
import com.wealth.common.utils.security.JwtTokenUtil;

// Rules carried over from the Node auth route: lowercase email, 5/20 attempts per 15 minutes, owner-only reset.
@Service
public class CustomerUserServiceImple implements IfCustomerUserService {

	private static final KarthiLogger LOGGER = new KarthiLogger(CustomerUserServiceImple.class);
	private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
	private static final Pattern MOBILE = Pattern.compile("^[0-9+ -]{7,20}$");
	private static final Pattern HOME_KEY = Pattern.compile("^[a-z0-9-]{1,40}$");
	// Verified against for an unknown email, so a missing user costs the same time as a wrong password.
	private static final String TIMING_HASH = "s1$AAECAwQFBgcICQoLDA0ODw$11kKyiyYAc8G7rp3KmncMc44YlkdllIqxOa7pq0fMaUtb3NvK4WtqmJiM16xEuVvAU9BejfXS-De92abLFHCng";

	private final IfWealthUserDao wealthUserDao;
	private final PasswordUtil passwordUtil;
	private final LoginRateLimiter rateLimiter;
	private final IfRequestContextService requestContextService;
	private final JwtTokenUtil jwtTokenUtil;
	private final String accessKey;
	private final EnvironmentSettings environmentSettings;
	private final long tokenLifetimeSeconds;
	private final IfAdminService adminService;
	private final IfGmailService gmailService;

	public CustomerUserServiceImple(IfWealthUserDao wealthUserDao, PasswordUtil passwordUtil,
			LoginRateLimiter rateLimiter, IfRequestContextService requestContextService, JwtTokenUtil jwtTokenUtil,
			EnvironmentSettings environmentSettings, @Value("${wealth.access.key:}") String accessKey,
			@Value("${jwt.access-token-lifetime-seconds:3600}") long tokenLifetimeSeconds, IfAdminService adminService, IfGmailService gmailService) {
		this.adminService = adminService;
		this.gmailService = gmailService;
		this.wealthUserDao = wealthUserDao;
		this.passwordUtil = passwordUtil;
		this.rateLimiter = rateLimiter;
		this.requestContextService = requestContextService;
		this.jwtTokenUtil = jwtTokenUtil;
		this.environmentSettings = environmentSettings;
		this.accessKey = accessKey;
		this.tokenLifetimeSeconds = tokenLifetimeSeconds;
	}

	@Override
	public LoginResponseDto login(LoginRequestDto request) {
		String methodName = "login";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String email = requireEmail(request == null ? null : request.getEmail());
		String password = requirePassword(request.getPassword());
		String ip = String.valueOf(RequestHeaderUtil.getIp());
		String ipKey = WealthServiceConstants.LOGIN_IP_KEY_PREFIX + ip;
		String emailKey = WealthServiceConstants.LOGIN_EMAIL_KEY_PREFIX + email;
		if (rateLimiter.count(ipKey) >= WealthServiceConstants.LOGIN_IP_LIMIT
				|| rateLimiter.count(emailKey) >= WealthServiceConstants.LOGIN_EMAIL_LIMIT) {
			throw new KarthiException(BaseError.TOO_MANY_LOGIN_ATTEMPTS);
		}
		PaginationDto paginationDto = new PaginationDto();
		paginationDto.setSearchText(email);
		WealthUserCredentialEntity user = wealthUserDao.findCredentialByEmail(paginationDto);
		boolean ok = user != null && passwordUtil.matches(password, user.getPasswordHash());
		if (user == null) {
			passwordUtil.matches(password, TIMING_HASH);
		}
		if (!ok) {
			rateLimiter.attempt(ipKey, WealthServiceConstants.LOGIN_IP_LIMIT, WealthServiceConstants.AUTH_WINDOW_SECONDS);
			rateLimiter.attempt(emailKey, WealthServiceConstants.LOGIN_EMAIL_LIMIT, WealthServiceConstants.AUTH_WINDOW_SECONDS);
			LOGGER.info(WealthServiceConstants.EXITING + methodName + WealthServiceConstants.LOG_REJECTED);
			throw new KarthiException(BaseError.PASSWORD_MISMATCH);
		}
		// Said only after the right password, so it tells a stranger nothing about which emails exist.
		if (Boolean.FALSE.equals(user.getActive())) {
			LOGGER.info(WealthServiceConstants.EXITING + methodName + WealthServiceConstants.LOG_REJECTED);
			throw new KarthiException(BaseError.USER_DEACTIVATED);
		}
		rateLimiter.reset(emailKey);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + WealthServiceConstants.LOG_SIGNED_IN);
		return signedIn(GenericAssembler.toDTO(user, UserDto.class), user.getSessionVersion());
	}

	@Override
	public LoginResponseDto signInVerified(String userId) {
		PaginationDto paginationDto = new PaginationDto();
		paginationDto.setSearchText(userId);
		WealthUserCredentialEntity user = wealthUserDao.findCredentialById(paginationDto);
		if (user == null) {
			throw new KarthiException(BaseError.PASSKEY_FAILED);
		}
		if (Boolean.FALSE.equals(user.getActive())) {
			throw new KarthiException(BaseError.USER_DEACTIVATED);
		}
		LOGGER.info(WealthServiceConstants.EXITING + "login" + WealthServiceConstants.LOG_SIGNED_IN);
		return signedIn(GenericAssembler.toDTO(user, UserDto.class), user.getSessionVersion());
	}

	@Override
	public LoginResponseDto register(RegisterRequestDto request) {
		String methodName = "register";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String email = requireEmail(request == null ? null : request.getEmail());
		String password = requirePassword(request.getPassword());
		limitAuthPerIp();
		if (!secretKeyMatches(request.getSecretKey())) {
			throw new KarthiException(BaseError.SECURITY_KEY_MISMATCH);
		}
		throwOnPasswordProblem(password);
		WealthUserEntity created = wealthUserDao.insertUser(credentialFor(email, password));
		if (created == null) {
			throw new KarthiException(BaseError.EMAILID_ALREADY_PRESENT);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return signedIn(GenericAssembler.toDTO(created, UserDto.class), created.getSessionVersion());
	}

	@Override
	public UserDto me() {
		ThreadLocalDto context = RequestHeaderUtil.getThreadLocalDto();
		if (context == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		PaginationDto paginationDto = new PaginationDto();
		paginationDto.setId(context.getUserId());
		WealthUserEntity user = wealthUserDao.findById(paginationDto);
		if (user == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		return profileOf(user);
	}

	private UserDto profileOf(WealthUserEntity user) {
		UserDto dto = GenericAssembler.toDTO(user, UserDto.class);
		dto.setMenus(menusFor(user.getRole()));
		dto.setDisplayName(user.getDisplayName());
		dto.setMobile(user.getMobile());
		dto.setDateFormat(user.getPrefDateFormat());
		dto.setHomeScreen(user.getPrefHome());
		dto.setUpiId(user.getUpiId());
		return dto;
	}

	@Override
	public UserDto profileSave(ProfileSaveRequestDto request) {
		String methodName = "profileSave";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		ThreadLocalDto context = RequestHeaderUtil.getThreadLocalDto();
		if (context == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String name = blankToNull(request.getDisplayName());
		String mobile = blankToNull(request.getMobile());
		String format = blankToNull(request.getDateFormat());
		String home = blankToNull(request.getHomeScreen());
		String upi = blankToNull(request.getUpiId());
		if ((upi != null && (upi.length() > WealthServiceConstants.PROFILE_UPI_MAX || !PersonMatcher.UPI_ID.matcher(upi).matches())) || (name != null && (name.length() > WealthServiceConstants.PROFILE_NAME_MAX || name.chars().anyMatch(c -> c < ' ' || c == 127))) || (mobile != null && !MOBILE.matcher(mobile).matches())
				|| (format != null && !WealthServiceConstants.PROFILE_DATE_FORMATS.contains(format)) || (home != null && !HOME_KEY.matcher(home).matches())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		WealthUserEntity entity = new WealthUserEntity();
		entity.setId(context.getUserId());
		entity.setDisplayName(name);
		entity.setMobile(mobile);
		entity.setPrefDateFormat(format);
		entity.setPrefHome(home);
		entity.setUpiId(upi);
		WealthUserEntity saved = wealthUserDao.updateProfile(entity);
		if (saved == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		requestContextService.evict(saved.getId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return profileOf(saved);
	}

	@Override
	public void changePassword(PasswordChangeRequestDto request) {
		String methodName = "changePassword";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		ThreadLocalDto context = RequestHeaderUtil.getThreadLocalDto();
		if (context == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		String current = requirePassword(request == null ? null : request.getCurrentPassword());
		String next = requirePassword(request.getNewPassword());
		PaginationDto lookup = new PaginationDto();
		lookup.setId(context.getUserId());
		WealthUserEntity user = wealthUserDao.findById(lookup);
		if (user == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		String emailKey = requireCurrentPassword(user, current);
		throwOnPasswordProblem(next);
		WealthUserEntity updated = wealthUserDao.updatePassword(credentialFor(user.getEmail(), next));
		if (updated == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		rateLimiter.reset(emailKey);
		requestContextService.evict(updated.getId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
	}

	// The signed-in user proves it is them. A wrong password counts like a failed sign-in. Gives back the limiter key, to clear once the action is done.
	private String requireCurrentPassword(WealthUserEntity user, String current) {
		String emailKey = WealthServiceConstants.LOGIN_EMAIL_KEY_PREFIX + user.getEmail();
		if (rateLimiter.count(emailKey) >= WealthServiceConstants.LOGIN_EMAIL_LIMIT) {
			throw new KarthiException(BaseError.TOO_MANY_LOGIN_ATTEMPTS);
		}
		PaginationDto byEmail = new PaginationDto();
		byEmail.setSearchText(user.getEmail());
		WealthUserCredentialEntity credential = wealthUserDao.findCredentialByEmail(byEmail);
		if (credential == null || !passwordUtil.matches(current, credential.getPasswordHash())) {
			rateLimiter.attempt(emailKey, WealthServiceConstants.LOGIN_EMAIL_LIMIT, WealthServiceConstants.AUTH_WINDOW_SECONDS);
			throw new KarthiException(BaseError.PASSWORD_MISMATCH);
		}
		return emailKey;
	}

	@Override
	public void deleteOwnAccount(AccountDeleteRequestDto request) {
		String methodName = "deleteOwnAccount";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		ThreadLocalDto context = RequestHeaderUtil.getThreadLocalDto();
		if (context == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		String current = requirePassword(request == null ? null : request.getCurrentPassword());
		PaginationDto lookup = new PaginationDto();
		lookup.setId(context.getUserId());
		WealthUserEntity user = wealthUserDao.findById(lookup);
		if (user == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		// The demo sign-in is shared by many people, and one active admin must always remain.
		if (WealthServiceConstants.ROLE_DEMO.equals(user.getRole())) {
			throw new KarthiException(BaseError.DEMO_ACCOUNT_KEPT);
		}
		if (WealthServiceConstants.ROLE_ADMIN.equals(user.getRole()) && activeAdmins() <= 1) {
			throw new KarthiException(BaseError.ONLY_ADMIN_ACCOUNT);
		}
		String emailKey = requireCurrentPassword(user, current);
		if (request.getEmail() == null || !request.getEmail().trim().equalsIgnoreCase(user.getEmail())) {
			throw new KarthiException(BaseError.USER_REMOVE_EMAIL_MISMATCH);
		}
		try {
			gmailService.endAccessAtGoogle();
		} catch (RuntimeException e) {
			// Google not answering never stops the deletion: the tokens are deleted here either way.
			LOGGER.warn("Gmail access could not be ended at Google: " + e.getClass().getSimpleName());
		}
		UserRemovedDto removed = adminService.removeAccount(user.getId(), user.getEmail(), true);
		rateLimiter.reset(emailKey);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | tables=" + removed.getTables() + " rows=" + removed.getRows());
	}

	private long activeAdmins() {
		return wealthUserDao.findAll().stream().filter(one -> WealthServiceConstants.ROLE_ADMIN.equals(one.getRole()) && !Boolean.FALSE.equals(one.getActive())).count();
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text.trim();
	}

	@Override
	public void logout() {
		requestContextService.evict(RequestHeaderUtil.getUserId());
	}

	@Override
	public void resetPassword(PasswordResetRequestDto request) {
		String methodName = "resetPassword";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		requestContextService.requireMenu(WealthServiceConstants.MENU_SETTINGS_PASSWORD);
		String email = requireEmail(request == null ? null : request.getEmail());
		String newPassword = requirePassword(request.getNewPassword());
		limitAuthPerIp();
		throwOnPasswordProblem(newPassword);
		// A role that was given this screen can reset any password except an admin's: that stays with an admin, or the screen would be a way to take over the admin account.
		PaginationDto byEmail = new PaginationDto();
		byEmail.setSearchText(email);
		WealthUserCredentialEntity target = wealthUserDao.findCredentialByEmail(byEmail);
		if (target != null && WealthServiceConstants.ROLE_ADMIN.equals(target.getRole())) {
			requestContextService.requireAdmin();
		}
		WealthUserEntity updated = wealthUserDao.updatePassword(credentialFor(email, newPassword));
		if (updated == null) {
			throw new KarthiException(BaseError.USER_NOT_FOUND);
		}
		requestContextService.evict(updated.getId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
	}

	private LoginResponseDto signedIn(UserDto user, Integer sessionVersion) {
		user.setMenus(menusFor(user.getRole()));
		String token = jwtTokenUtil.generateToken(user.getId(),
				Map.of(WealthServiceConstants.SESSION_VERSION_CLAIM, sessionVersion));
		LoginResponseDto response = new LoginResponseDto();
		response.setToken(token);
		response.setExpiresIn(tokenLifetimeSeconds);
		response.setUser(user);
		return response;
	}

	// null means every menu (admin, or a role with nothing saved).
	private List<String> menusFor(String role) {
		if (WealthServiceConstants.ROLE_ADMIN.equals(role)) {
			return null;
		}
		PaginationDto paginationDto = new PaginationDto();
		paginationDto.setSearchText(role);
		String csv = wealthUserDao.findMenusByRole(paginationDto);
		return csv == null || csv.isBlank() ? null : Arrays.asList(csv.split(","));
	}

	private void limitAuthPerIp() {
		if (!rateLimiter.attempt(WealthServiceConstants.AUTH_IP_KEY_PREFIX + RequestHeaderUtil.getIp(),
				WealthServiceConstants.AUTH_IP_LIMIT,
				WealthServiceConstants.AUTH_WINDOW_SECONDS)) {
			throw new KarthiException(BaseError.TOO_MANY_LOGIN_ATTEMPTS);
		}
	}

	private WealthUserCredentialEntity credentialFor(String email, String password) {
		WealthUserCredentialEntity credential = new WealthUserCredentialEntity();
		credential.setEmail(email);
		credential.setPasswordHash(passwordUtil.hash(password));
		return credential;
	}

	// The code is the admin's saved one, or the server's WEALTH_ACCESS_KEY; an empty code means sign-up is closed.
	private boolean secretKeyMatches(String supplied) {
		String code = environmentSettings.signupCode(accessKey);
		if (code == null || code.isBlank() || supplied == null) {
			return false;
		}
		return MessageDigest.isEqual(supplied.getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8));
	}

	private void throwOnPasswordProblem(String password) {
		String problem = passwordUtil.passwordProblem(password);
		if (problem != null) {
			throw new KarthiException(problem);
		}
	}

	private static String requireEmail(String raw) {
		String email = raw == null ? "" : raw.trim().toLowerCase();
		if (email.isEmpty()) {
			throw new KarthiException(BaseError.EMAIL_CANNOT_BE_NULL_OR_EMPTY);
		}
		if (email.length() > WealthServiceConstants.EMAIL_MAX_LENGTH || !EMAIL.matcher(email).matches()) {
			throw new KarthiException(BaseError.INVALID_EMAIL_FORMAT);
		}
		return email;
	}

	private static String requirePassword(String password) {
		if (password == null || password.isEmpty()) {
			throw new KarthiException(BaseError.PASSWORD_EMPTY);
		}
		if (password.length() > WealthServiceConstants.PASSWORD_MAX_LENGTH) {
			throw new KarthiException(BaseError.PASSWORD_TOO_LONG);
		}
		return password;
	}
}

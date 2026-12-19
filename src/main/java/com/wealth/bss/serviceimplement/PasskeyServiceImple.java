package com.wealth.bss.serviceimplement;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthPasskeyDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthPasskeyEntity;
import com.wealth.bss.common.model.entity.WealthUserCredentialEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusCacheService;
import com.wealth.bss.serviceinterface.IfCustomerUserService;
import com.wealth.bss.serviceinterface.IfPasskeyService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.customer.LoginResponseDto;
import com.wealth.common.model.dto.passkey.PasskeyDto;
import com.wealth.common.model.dto.passkey.PasskeyFinishRequestDto;
import com.wealth.common.model.dto.passkey.PasskeyListDto;
import com.wealth.common.model.dto.passkey.PasskeyStartDto;
import com.wealth.common.model.dto.passkey.PasskeyStartRequestDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;
import com.yubico.webauthn.AssertionRequest;
import com.yubico.webauthn.AssertionResult;
import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.FinishAssertionOptions;
import com.yubico.webauthn.FinishRegistrationOptions;
import com.yubico.webauthn.RegisteredCredential;
import com.yubico.webauthn.RegistrationResult;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.StartAssertionOptions;
import com.yubico.webauthn.StartRegistrationOptions;
import com.yubico.webauthn.data.AuthenticatorAssertionResponse;
import com.yubico.webauthn.data.AuthenticatorAttestationResponse;
import com.yubico.webauthn.data.AuthenticatorSelectionCriteria;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.ClientAssertionExtensionOutputs;
import com.yubico.webauthn.data.ClientRegistrationExtensionOutputs;
import com.yubico.webauthn.data.PublicKeyCredential;
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions;
import com.yubico.webauthn.data.PublicKeyCredentialDescriptor;
import com.yubico.webauthn.data.RelyingPartyIdentity;
import com.yubico.webauthn.data.ResidentKeyRequirement;
import com.yubico.webauthn.data.UserIdentity;
import com.yubico.webauthn.data.UserVerificationRequirement;

@Service
public class PasskeyServiceImple implements IfPasskeyService {

	private static final KarthiLogger LOGGER = new KarthiLogger(PasskeyServiceImple.class);
	private static final SecureRandom RANDOM = new SecureRandom();
	private static final String LOGIN = "login:";
	private static final String REGISTER = "register:";

	private final IfWealthPasskeyDao passkeyDao;
	private final IfWealthUserDao userDao;
	private final IfNexusCacheService cache;
	private final IfCustomerUserService customerUserService;
	private final LoginRateLimiter rateLimiter;
	private final CredentialRepository repository = new Repository();

	public PasskeyServiceImple(IfWealthPasskeyDao passkeyDao, IfWealthUserDao userDao, IfNexusCacheService cache, IfCustomerUserService customerUserService, LoginRateLimiter rateLimiter) {
		this.passkeyDao = passkeyDao;
		this.userDao = userDao;
		this.cache = cache;
		this.customerUserService = customerUserService;
		this.rateLimiter = rateLimiter;
	}

	@Override
	public PasskeyStartDto registerStart(PasskeyStartRequestDto request) {
		try {
			String origin = origin(request == null ? null : request.getOrigin());
			String userId = RequestHeaderUtil.getUserId();
			WealthUserEntity user = user(userId);
			List<WealthPasskeyEntity> mine = passkeyDao.findByUser(userId);
			if (user == null || mine.size() >= WealthServiceConstants.PASSKEY_MAX_PER_USER) {
				throw new KarthiException(BaseError.PASSKEY_FAILED);
			}
			ByteArray handle = mine.isEmpty() ? randomHandle() : bytes(mine.get(0).getUserHandle());
			UserIdentity identity = UserIdentity.builder().name(user.getEmail()).displayName(user.getEmail()).id(handle).build();
			PublicKeyCredentialCreationOptions options = relyingParty(origin).startRegistration(StartRegistrationOptions.builder().user(identity)
					.authenticatorSelection(AuthenticatorSelectionCriteria.builder().residentKey(ResidentKeyRequirement.REQUIRED).userVerification(UserVerificationRequirement.REQUIRED).build()).build());
			return started(REGISTER, userId + "\n" + options.toJson(), options.toCredentialsCreateJson());
		} catch (KarthiException e) {
			throw e;
		} catch (Exception e) {
			throw failed("register start", e);
		}
	}

	@Override
	public PasskeyListDto registerFinish(PasskeyFinishRequestDto request) {
		try {
			String origin = origin(request == null ? null : request.getOrigin());
			String userId = RequestHeaderUtil.getUserId();
			String stored = take(REGISTER, request.getChallengeId());
			int split = stored == null ? -1 : stored.indexOf('\n');
			if (split < 0 || !userId.equals(stored.substring(0, split)) || request.getCredential() == null || request.getCredential().isBlank()) {
				throw new KarthiException(BaseError.PASSKEY_FAILED);
			}
			PublicKeyCredentialCreationOptions options = PublicKeyCredentialCreationOptions.fromJson(stored.substring(split + 1));
			PublicKeyCredential<AuthenticatorAttestationResponse, ClientRegistrationExtensionOutputs> credential = PublicKeyCredential.parseRegistrationResponseJson(request.getCredential());
			RegistrationResult result = relyingParty(origin).finishRegistration(FinishRegistrationOptions.builder().request(options).response(credential).build());
			WealthPasskeyEntity row = new WealthPasskeyEntity();
			row.setUserId(userId);
			row.setCredentialId(result.getKeyId().getId().getBase64Url());
			row.setUserHandle(options.getUser().getId().getBase64Url());
			row.setPublicKey(result.getPublicKeyCose().getBase64Url());
			row.setSignCount(result.getSignatureCount());
			row.setLabel(label(request.getLabel()));
			row.setRpId(host(origin));
			passkeyDao.insert(row);
			LOGGER.info("Passkey added");
			return list();
		} catch (KarthiException e) {
			throw e;
		} catch (Exception e) {
			throw failed("register finish", e);
		}
	}

	@Override
	public PasskeyStartDto loginStart(PasskeyStartRequestDto request) {
		try {
			limitPerIp();
			AssertionRequest assertion = relyingParty(origin(request == null ? null : request.getOrigin())).startAssertion(StartAssertionOptions.builder().build());
			return started(LOGIN, assertion.toJson(), assertion.toCredentialsGetJson());
		} catch (KarthiException e) {
			throw e;
		} catch (Exception e) {
			throw failed("login start", e);
		}
	}

	@Override
	public LoginResponseDto loginFinish(PasskeyFinishRequestDto request) {
		try {
			limitPerIp();
			String origin = origin(request == null ? null : request.getOrigin());
			String stored = take(LOGIN, request.getChallengeId());
			if (stored == null || request.getCredential() == null || request.getCredential().isBlank()) {
				throw new KarthiException(BaseError.PASSKEY_FAILED);
			}
			AssertionRequest assertion = AssertionRequest.fromJson(stored);
			PublicKeyCredential<AuthenticatorAssertionResponse, ClientAssertionExtensionOutputs> credential = PublicKeyCredential.parseAssertionResponseJson(request.getCredential());
			AssertionResult result = relyingParty(origin).finishAssertion(FinishAssertionOptions.builder().request(assertion).response(credential).build());
			if (!result.isSuccess()) {
				throw new KarthiException(BaseError.PASSKEY_FAILED);
			}
			List<WealthPasskeyEntity> rows = passkeyDao.findByCredential(result.getCredential().getCredentialId().getBase64Url());
			if (rows.isEmpty()) {
				throw new KarthiException(BaseError.PASSKEY_FAILED);
			}
			passkeyDao.updateUsage(rows.get(0).getId(), result.getSignatureCount());
			LOGGER.info("Passkey sign-in checked");
			return customerUserService.signInVerified(rows.get(0).getUserId());
		} catch (KarthiException e) {
			throw e;
		} catch (Exception e) {
			throw failed("login finish", e);
		}
	}

	@Override
	public PasskeyListDto list() {
		PasskeyListDto out = new PasskeyListDto();
		for (WealthPasskeyEntity row : passkeyDao.findByUser(RequestHeaderUtil.getUserId())) {
			PasskeyDto dto = new PasskeyDto();
			dto.setId(row.getId());
			dto.setLabel(row.getLabel());
			dto.setCreatedAt(row.getCreatedAt());
			dto.setLastUsedAt(row.getLastUsedAt());
			out.getItems().add(dto);
		}
		return out;
	}

	@Override
	public PasskeyListDto remove(IdRequestDto request) {
		String id = request == null ? null : request.getId();
		if (id == null || !id.matches(WealthServiceConstants.UUID_PATTERN)) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (!passkeyDao.deleteOwn(id, RequestHeaderUtil.getUserId())) {
			throw new KarthiException(BaseError.PASSKEY_NOT_FOUND);
		}
		return list();
	}

	private PasskeyStartDto started(String kind, String stored, String options) {
		String id = UUID.randomUUID().toString();
		cache.put(WealthServiceConstants.PASSKEY_KEY_PREFIX + kind + id, stored, Duration.ofSeconds(WealthServiceConstants.PASSKEY_CHALLENGE_SECONDS));
		PasskeyStartDto out = new PasskeyStartDto();
		out.setChallengeId(id);
		out.setOptions(options);
		return out;
	}

	// One use: the challenge is read and removed; a second answer to the same challenge finds nothing.
	private String take(String kind, String challengeId) {
		if (challengeId == null || !challengeId.matches(WealthServiceConstants.UUID_PATTERN)) {
			return null;
		}
		String key = WealthServiceConstants.PASSKEY_KEY_PREFIX + kind + challengeId;
		String value = cache.get(key);
		return value != null && cache.remove(key) ? value : null;
	}

	private void limitPerIp() {
		if (!rateLimiter.attempt(WealthServiceConstants.AUTH_IP_KEY_PREFIX + RequestHeaderUtil.getIp(), WealthServiceConstants.AUTH_IP_LIMIT, WealthServiceConstants.AUTH_WINDOW_SECONDS)) {
			throw new KarthiException(BaseError.TOO_MANY_LOGIN_ATTEMPTS);
		}
	}

	private static String origin(String origin) {
		if (origin == null || !WealthServiceConstants.PASSKEY_ORIGINS.contains(origin)) {
			throw new KarthiException(BaseError.PASSKEY_FAILED);
		}
		return origin;
	}

	private static String host(String origin) {
		return URI.create(origin).getHost();
	}

	private RelyingParty relyingParty(String origin) {
		return RelyingParty.builder().identity(RelyingPartyIdentity.builder().id(host(origin)).name(WealthServiceConstants.PASSKEY_RP_NAME).build()).credentialRepository(repository)
				.origins(Set.of(origin)).build();
	}

	private WealthUserEntity user(String userId) {
		PaginationDto paginationDto = new PaginationDto();
		paginationDto.setId(userId);
		return userDao.findById(paginationDto);
	}

	private static String label(String label) {
		String clean = label == null ? "" : label.trim();
		if (clean.isEmpty()) {
			return "Passkey";
		}
		return clean.length() > WealthServiceConstants.PASSKEY_LABEL_MAX ? clean.substring(0, WealthServiceConstants.PASSKEY_LABEL_MAX) : clean;
	}

	private static ByteArray randomHandle() {
		byte[] handle = new byte[WealthServiceConstants.PASSKEY_HANDLE_BYTES];
		RANDOM.nextBytes(handle);
		return new ByteArray(handle);
	}

	private static ByteArray bytes(String base64Url) {
		try {
			return ByteArray.fromBase64Url(base64Url);
		} catch (com.yubico.webauthn.data.exception.Base64UrlException e) {
			throw new IllegalStateException("A stored passkey value is not base64url");
		}
	}

	private static KarthiException failed(String step, Exception e) {
		LOGGER.warn("Passkey " + step + " failed: " + e.getClass().getSimpleName());
		return new KarthiException(BaseError.PASSKEY_FAILED);
	}

	// What the library asks about stored passkeys. A passkey is found by its credential id (and the user handle it was made with).
	private final class Repository implements CredentialRepository {

		@Override
		public Set<PublicKeyCredentialDescriptor> getCredentialIdsForUsername(String username) {
			Set<PublicKeyCredentialDescriptor> ids = new HashSet<>();
			WealthUserCredentialEntity user = byEmail(username);
			if (user != null) {
				for (WealthPasskeyEntity row : passkeyDao.findByUser(user.getId())) {
					ids.add(PublicKeyCredentialDescriptor.builder().id(bytes(row.getCredentialId())).build());
				}
			}
			return ids;
		}

		@Override
		public Optional<ByteArray> getUserHandleForUsername(String username) {
			WealthUserCredentialEntity user = byEmail(username);
			if (user == null) {
				return Optional.empty();
			}
			return passkeyDao.findByUser(user.getId()).stream().findFirst().map(row -> bytes(row.getUserHandle()));
		}

		@Override
		public Optional<String> getUsernameForUserHandle(ByteArray userHandle) {
			return passkeyDao.findByHandle(userHandle.getBase64Url()).stream().findFirst().map(row -> {
				WealthUserEntity user = user(row.getUserId());
				return user == null ? null : user.getEmail();
			});
		}

		@Override
		public Optional<RegisteredCredential> lookup(ByteArray credentialId, ByteArray userHandle) {
			return passkeyDao.findByCredential(credentialId.getBase64Url()).stream().filter(row -> row.getUserHandle().equals(userHandle.getBase64Url())).findFirst().map(this::registered);
		}

		@Override
		public Set<RegisteredCredential> lookupAll(ByteArray credentialId) {
			Set<RegisteredCredential> all = new HashSet<>();
			for (WealthPasskeyEntity row : passkeyDao.findByCredential(credentialId.getBase64Url())) {
				all.add(registered(row));
			}
			return all;
		}

		private RegisteredCredential registered(WealthPasskeyEntity row) {
			return RegisteredCredential.builder().credentialId(bytes(row.getCredentialId())).userHandle(bytes(row.getUserHandle())).publicKeyCose(bytes(row.getPublicKey()))
					.signatureCount(row.getSignCount()).build();
		}

		private WealthUserCredentialEntity byEmail(String email) {
			PaginationDto paginationDto = new PaginationDto();
			paginationDto.setSearchText(email);
			return userDao.findCredentialByEmail(paginationDto);
		}
	}
}

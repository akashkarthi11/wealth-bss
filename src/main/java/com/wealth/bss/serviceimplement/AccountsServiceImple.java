package com.wealth.bss.serviceimplement;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthAccountBalanceDao;
import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthAccountSplitDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountBalanceEntity;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthAccountSplitBalanceEntity;
import com.wealth.bss.common.model.entity.WealthAccountSplitEntity;
import com.wealth.bss.common.model.entity.WealthAccountSplitMoveEntity;
import com.wealth.bss.common.model.entity.WealthAccountSubtypeEntity;
import com.wealth.bss.common.model.entity.WealthCardDayEntity;
import com.wealth.bss.config.CardCycle;
import com.fasterxml.jackson.core.type.TypeReference;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfAccountsService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.assembler.GenericAssembler;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.AccountIdRequestDto;
import com.wealth.common.model.dto.CachedValueDto;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.account.AccountBillingRequestDto;
import com.wealth.common.model.dto.account.AccountCardRequestDto;
import com.wealth.common.model.dto.account.AccountBalanceDto;
import com.wealth.common.model.dto.account.AccountCreateRequestDto;
import com.wealth.common.model.dto.account.AccountUpdateRequestDto;
import com.wealth.common.model.dto.account.BalanceRecordRequestDto;
import com.wealth.common.model.dto.account.BalanceRecordResultDto;
import com.wealth.common.model.dto.account.FdTermsRequestDto;
import com.wealth.common.model.dto.account.AccountDetailDto;
import com.wealth.common.model.dto.account.AccountDto;
import com.wealth.common.model.dto.account.AccountSplitDto;
import com.wealth.common.model.dto.account.AccountSubtypeDto;
import com.wealth.common.model.dto.account.AccountTotalsDto;
import com.wealth.common.model.dto.account.AccountsOverviewDto;
import com.wealth.common.model.dto.account.BankDto;
import com.wealth.common.model.dto.account.FdTermsDto;
import com.wealth.common.model.dto.account.SplitMoveDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class AccountsServiceImple implements IfAccountsService {

	private static final KarthiLogger LOGGER = new KarthiLogger(AccountsServiceImple.class);

	private static final Pattern ID_SHAPE = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

	private final IfWealthAccountDao wealthAccountDao;
	private final IfWealthAccountBalanceDao wealthAccountBalanceDao;
	private final IfWealthAccountSplitDao wealthAccountSplitDao;
	private final IfWealthInvestmentDao wealthInvestmentDao;
	private final IfNexusReadService nexusReadService;
	private final IfRequestContextService requestContextService;

	public AccountsServiceImple(IfWealthAccountDao wealthAccountDao, IfWealthAccountBalanceDao wealthAccountBalanceDao,
			IfWealthAccountSplitDao wealthAccountSplitDao, IfWealthInvestmentDao wealthInvestmentDao, IfNexusReadService nexusReadService,
			IfRequestContextService requestContextService) {
		this.nexusReadService = nexusReadService;
		this.requestContextService = requestContextService;
		this.wealthAccountDao = wealthAccountDao;
		this.wealthAccountBalanceDao = wealthAccountBalanceDao;
		this.wealthAccountSplitDao = wealthAccountSplitDao;
		this.wealthInvestmentDao = wealthInvestmentDao;
	}

	// The overview is not computed on every call: the nexus returns it from its cache and refreshes it when it is older than the refresh time (rules 10).
	@Override
	public AccountsOverviewDto overview() {
		return stamp(nexusReadService.read(WealthServiceConstants.NEXUS_READ_ACCOUNTS, AccountsOverviewDto.class, this::buildOverview));
	}

	@Override
	public AccountsOverviewDto refresh() {
		return stamp(nexusReadService.hardRefresh(WealthServiceConstants.NEXUS_READ_ACCOUNTS, AccountsOverviewDto.class, this::buildOverview));
	}

	private AccountsOverviewDto stamp(CachedValueDto<AccountsOverviewDto> cached) {
		AccountsOverviewDto overview = cached.getData();
		overview.setFetchedAt(cached.getFetchedAt());
		overview.setStale(cached.isStale());
		return overview;
	}

	// The latest balance of each of the caller's accounts with the net move of the transactions dated after it added (rules 13): the balance shown on the list and on the account page, marked Estimate
	// when a transaction moved it. The balance itself is never written, so a delete or a dismissal moves it back.
	private Map<String, WealthAccountBalanceEntity> latestWithMoves(PaginationDto paginationDto) {
		Map<String, WealthAccountBalanceEntity> latest = new HashMap<>();
		for (WealthAccountBalanceEntity balance : wealthAccountBalanceDao.findLatestByUser(paginationDto)) {
			latest.put(balance.getAccountId(), balance);
		}
		for (WealthAccountBalanceEntity move : wealthAccountBalanceDao.findMovementsByUser(paginationDto)) {
			WealthAccountBalanceEntity base = latest.get(move.getAccountId());
			if (base == null && move.getBalance() != null && move.getBalance().signum() != 0) {
				// no saved balance yet: the transactions alone give an estimate from zero, with no as-of date
				base = new WealthAccountBalanceEntity();
				base.setAccountId(move.getAccountId());
				base.setBalance(BigDecimal.ZERO);
				latest.put(move.getAccountId(), base);
			}
			if (base != null && move.getBalance() != null && move.getBalance().signum() != 0 && !WealthServiceConstants.BALANCE_PENDING_RECONCILIATION.equals(base.getStatus())) {
				base.setBalance(base.getBalance().add(move.getBalance()));
				base.setStatus(WealthServiceConstants.BALANCE_ESTIMATED);
			}
		}
		return latest;
	}

	private AccountsOverviewDto buildOverview() {
		return buildOverview(caller());
	}

	// The same read for any user, with no request behind it (the nightly net worth job).
	@Override
	public AccountsOverviewDto overviewOf(String userId) {
		PaginationDto paginationDto = new PaginationDto();
		paginationDto.setUserId(userId);
		return buildOverview(paginationDto);
	}

	private AccountsOverviewDto buildOverview(PaginationDto paginationDto) {
		String methodName = "overview";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		Map<String, WealthAccountSubtypeEntity> subtypes = subtypesByCode();
		Map<String, WealthAccountBalanceEntity> latest = latestWithMoves(paginationDto);
		Map<String, WealthAccountBalanceEntity> held = holdingValues(paginationDto);
		Map<String, BankDto> banks = new LinkedHashMap<>();
		AccountTotalsDto totals = emptyTotals();
		List<AccountDto> investmentAccounts = new ArrayList<>();
		List<AccountDto> closedAccounts = new ArrayList<>();
		for (WealthAccountEntity entity : wealthAccountDao.findByUser(paginationDto)) {
			WealthAccountSubtypeEntity subtype = subtypes.get(entity.getSubtypeCode());
			if (WealthServiceConstants.ACCOUNT_CLOSED.equals(entity.getStatus())) {
				closedAccounts.add(toAccount(entity, subtype, valued(subtype, held.get(entity.getId()), latest.get(entity.getId()))));
				continue;
			}
			if (!WealthServiceConstants.ACCOUNT_ACTIVE.equals(entity.getStatus())) {
				continue;
			}
			WealthAccountBalanceEntity value = valued(subtype, held.get(entity.getId()), latest.get(entity.getId()));
			AccountDto account = toAccount(entity, subtype, value);
			BigDecimal rupees = rupees(account, subtype, value);
			add(totals, account, rupees);
			// A broker account valued by its holdings (demat) is an investment, not a bank account: it counts in the totals and shows on Investments.
			if (subtype != null && WealthServiceConstants.VALUATION_HOLDINGS.equals(subtype.getValuation())) {
				investmentAccounts.add(account);
				continue;
			}
			BankDto bank = banks.computeIfAbsent(entity.getBankName(), name -> newBank(name));
			bank.getAccounts().add(account);
			add(bank.getTotals(), account, rupees);
		}
		for (BankDto bank : banks.values()) {
			close(bank.getTotals());
		}
		close(totals);
		AccountsOverviewDto overview = new AccountsOverviewDto();
		overview.setTotals(totals);
		overview.setBanks(new ArrayList<>(banks.values()));
		overview.setInvestmentAccounts(investmentAccounts);
		overview.setClosedAccounts(closedAccounts);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | banks=" + banks.size());
		return overview;
	}

	// A bank has no table of its own: it is the institution text of its accounts, so it appears with its first account. A new account starts with an unknown balance.
	@Override
	public AccountDto create(AccountCreateRequestDto request) {
		String methodName = "create";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		WealthAccountSubtypeEntity subtype = request == null || request.getSubtype() == null ? null : subtypesByCode().get(request.getSubtype().trim());
		// Any user may add an investment account (valued by holdings); every other type stays admin only.
		if (!holdingsValued(subtype)) {
			requestContextService.requireAdmin();
		}
		if (request == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (subtype == null) {
			throw new KarthiException(BaseError.ACCOUNT_TYPE_INVALID);
		}
		String institution = clean(request.getInstitution(), WealthServiceConstants.ACCOUNT_TEXT_MAX_LENGTH);
		String name = clean(request.getName(), WealthServiceConstants.ACCOUNT_TEXT_MAX_LENGTH);
		String masked = clean(request.getMaskedIdentifier(), WealthServiceConstants.ACCOUNT_MASK_MAX_LENGTH);
		if (institution.isEmpty() || name.isEmpty() || (request.getMaskedIdentifier() != null && request.getMaskedIdentifier().trim().length() > WealthServiceConstants.ACCOUNT_MASK_MAX_LENGTH)
				|| (request.getInstitution() != null && request.getInstitution().trim().length() > WealthServiceConstants.ACCOUNT_TEXT_MAX_LENGTH)
				|| (request.getName() != null && request.getName().trim().length() > WealthServiceConstants.ACCOUNT_TEXT_MAX_LENGTH)) {
			throw new KarthiException(BaseError.ACCOUNT_DETAILS_INVALID);
		}
		String currency = request.getCurrency() == null || request.getCurrency().isBlank()
				? (WealthServiceConstants.SUBTYPE_US_BROKERAGE.equals(subtype.getCode()) ? WealthServiceConstants.CURRENCY_USD : WealthServiceConstants.CURRENCY_INR)
				: request.getCurrency().trim().toUpperCase();
		if (!WealthServiceConstants.CURRENCY_INR.equals(currency) && !WealthServiceConstants.CURRENCY_USD.equals(currency)) {
			throw new KarthiException(BaseError.ACCOUNT_CURRENCY_INVALID);
		}
		FdTermsDto terms = request.getFdTerms();
		if (terms != null && (!WealthServiceConstants.SUBTYPE_FIXED_DEPOSIT.equals(subtype.getCode()) || !validTerms(terms))) {
			throw new KarthiException(BaseError.FD_TERMS_INVALID);
		}
		WealthAccountEntity entity = new WealthAccountEntity();
		entity.setUserId(RequestHeaderUtil.getUserId());
		entity.setAccountKey(accountKey(institution, subtype.getCode(), name, masked));
		entity.setBankName(institution);
		entity.setAccountName(name);
		entity.setSubtypeCode(subtype.getCode());
		entity.setMaskedIdentifier(masked.isEmpty() ? null : masked);
		entity.setCurrency(currency);
		if (terms != null) {
			entity.setFdPrincipal(terms.getPrincipal());
			entity.setFdBookedOn(terms.getBookedOn());
			entity.setFdMaturityOn(terms.getMaturityOn());
			entity.setFdPayout(terms.getPayout());
			entity.setFdCompounding(terms.getCompounding());
		}
		WealthAccountEntity saved = wealthAccountDao.insert(entity);
		if (saved == null) {
			throw new KarthiException(BaseError.ACCOUNT_EXISTS);
		}
		evictAccountViews(entity.getUserId());
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INVESTMENTS, entity.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return toAccount(saved, subtype, null);
	}

	@Override
	public BalanceRecordResultDto recordBalance(BalanceRecordRequestDto request) {
		String methodName = "recordBalance";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || !isId(request.getAccountId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		PaginationDto paginationDto = caller();
		paginationDto.setId(request.getAccountId());
		WealthAccountEntity account = wealthAccountDao.findById(paginationDto);
		requireAdminUnlessHoldings(account);
		if (account == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		WealthAccountSubtypeEntity subtype = subtypesByCode().get(account.getSubtypeCode());
		if (!WealthServiceConstants.ACCOUNT_ACTIVE.equals(account.getStatus()) || subtype == null || !WealthServiceConstants.VALUATION_BALANCE.equals(subtype.getValuation())) {
			throw new KarthiException(BaseError.BALANCE_NOT_ALLOWED);
		}
		String status = request.getStatus() == null || request.getStatus().isBlank() ? WealthServiceConstants.BALANCE_VERIFIED : request.getStatus().trim();
		long now = System.currentTimeMillis();
		Timestamp asOf = request.getAsOf() == null ? new Timestamp(now) : request.getAsOf();
		if (request.getBalance() == null || request.getBalance().abs().doubleValue() > WealthServiceConstants.BALANCE_ABS_MAX || asOf.getTime() > now
				|| !(WealthServiceConstants.BALANCE_VERIFIED.equals(status) || WealthServiceConstants.BALANCE_REPORTED.equals(status))) {
			throw new KarthiException(BaseError.BALANCE_INVALID);
		}
		String note = request.getNote() == null || request.getNote().isBlank() ? null : request.getNote().trim().substring(0, Math.min(request.getNote().trim().length(), WealthServiceConstants.BALANCE_NOTE_MAX_LENGTH));
		BigDecimal balance = request.getBalance();
		BigDecimal available = account.getCombinedCardId() == null ? null : cardAvailable(account.getCombinedCardId(), LocalDate.now(ZoneId.of(WealthServiceConstants.BROKER_ZONE)));
		if (available != null) {
			balance = request.getBalance().subtract(available).max(BigDecimal.ZERO);
			if (note == null) {
				note = String.format(WealthServiceConstants.BALANCE_COMBINED_NOTE, request.getBalance().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(), available.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
			}
		}
		WealthAccountBalanceEntity entity = new WealthAccountBalanceEntity();
		entity.setUserId(paginationDto.getUserId());
		entity.setAccountId(account.getId());
		entity.setAsOf(asOf);
		entity.setBalance(balance);
		entity.setStatus(status);
		entity.setNote(note);
		entity.setEnteredBy(WealthServiceConstants.ACTOR_OWNER);
		BalanceRecordResultDto result = new BalanceRecordResultDto();
		if (request.isDryRun()) {
			result.setBalance(GenericAssembler.toDTO(entity, AccountBalanceDto.class));
			return result;
		}
		WealthAccountBalanceEntity saved = wealthAccountBalanceDao.insert(entity);
		if (saved == null) {
			result.setReason(WealthServiceConstants.BALANCE_ALREADY_STORED);
			return result;
		}
		if (WealthServiceConstants.SUBTYPES_WITH_ACCOUNT_COPY.contains(account.getSubtypeCode()) && WealthServiceConstants.BALANCE_VERIFIED.equals(status)) {
			wealthAccountBalanceDao.updateAccountCopy(entity);
		}
		evictAccountViews(entity.getUserId());
		result.setStored(true);
		result.setBalance(GenericAssembler.toDTO(saved, AccountBalanceDto.class));
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return result;
	}

	@Override
	public AccountDto updateFdTerms(FdTermsRequestDto request) {
		String methodName = "updateFdTerms";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || !isId(request.getAccountId()) || request.getFdTerms() == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		PaginationDto paginationDto = caller();
		paginationDto.setId(request.getAccountId());
		WealthAccountEntity account = wealthAccountDao.findById(paginationDto);
		requireAdminUnlessHoldings(account);
		if (account == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		FdTermsDto terms = request.getFdTerms();
		if (!WealthServiceConstants.SUBTYPE_FIXED_DEPOSIT.equals(account.getSubtypeCode()) || !validTerms(terms)) {
			throw new KarthiException(BaseError.FD_TERMS_INVALID);
		}
		WealthAccountEntity change = new WealthAccountEntity();
		change.setUserId(paginationDto.getUserId());
		change.setId(account.getId());
		change.setFdPrincipal(terms.getPrincipal());
		change.setFdBookedOn(terms.getBookedOn());
		change.setFdMaturityOn(terms.getMaturityOn());
		change.setFdPayout(terms.getPayout());
		change.setFdCompounding(terms.getCompounding());
		WealthAccountEntity saved = wealthAccountDao.updateFdTerms(change);
		if (saved == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		evictAccountViews(change.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return toAccount(saved, subtypesByCode().get(saved.getSubtypeCode()), null);
	}

	@Override
	public AccountDto closeAccount(AccountIdRequestDto request) {
		return changeStatus(request, WealthServiceConstants.ACCOUNT_ACTIVE, WealthServiceConstants.ACCOUNT_CLOSED, "closeAccount");
	}

	@Override
	public AccountDto reopenAccount(AccountIdRequestDto request) {
		return changeStatus(request, WealthServiceConstants.ACCOUNT_CLOSED, WealthServiceConstants.ACCOUNT_ACTIVE, "reopenAccount");
	}

	// from -> to for one of the caller's accounts; an account already at `to` is returned as it is.
	private AccountDto changeStatus(AccountIdRequestDto request, String from, String to, String methodName) {
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || !isId(request.getAccountId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		PaginationDto paginationDto = caller();
		paginationDto.setId(request.getAccountId());
		WealthAccountEntity account = wealthAccountDao.findById(paginationDto);
		requireAdminUnlessHoldings(account);
		if (account == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		if (to.equals(account.getStatus())) {
			return toAccount(account, subtypesByCode().get(account.getSubtypeCode()), null);
		}
		if (!from.equals(account.getStatus())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		WealthAccountEntity change = new WealthAccountEntity();
		change.setUserId(paginationDto.getUserId());
		change.setId(account.getId());
		change.setStatus(to);
		WealthAccountEntity saved = wealthAccountDao.updateStatus(change);
		if (saved == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		evictAccountViews(change.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return toAccount(saved, subtypesByCode().get(saved.getSubtypeCode()), null);
	}

	// The caller's own investment account (valued by holdings) is open to any user; any other account, or none found, needs an admin.
	private void requireAdminUnlessHoldings(WealthAccountEntity account) {
		if (account == null || !holdingsValued(subtypesByCode().get(account.getSubtypeCode()))) {
			requestContextService.requireAdmin();
		}
	}

	// Edits the institution, name and masked identifier of the caller's own active investment account; the account key and every other column stay.
	@Override
	public AccountDto update(AccountUpdateRequestDto request) {
		String methodName = "update";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || !isId(request.getAccountId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		PaginationDto paginationDto = caller();
		paginationDto.setId(request.getAccountId());
		WealthAccountEntity account = wealthAccountDao.findById(paginationDto);
		WealthAccountSubtypeEntity subtype = account == null ? null : subtypesByCode().get(account.getSubtypeCode());
		if (account == null || !WealthServiceConstants.ACCOUNT_ACTIVE.equals(account.getStatus()) || !holdingsValued(subtype)) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		String institution = request.getInstitution() == null ? "" : request.getInstitution().trim();
		String name = request.getName() == null ? "" : request.getName().trim();
		String masked = request.getMaskedIdentifier() == null ? "" : request.getMaskedIdentifier().trim();
		if (institution.isEmpty() || name.isEmpty() || institution.length() > WealthServiceConstants.ACCOUNT_TEXT_MAX_LENGTH || name.length() > WealthServiceConstants.ACCOUNT_TEXT_MAX_LENGTH
				|| masked.length() > WealthServiceConstants.ACCOUNT_MASK_MAX_LENGTH) {
			throw new KarthiException(BaseError.ACCOUNT_DETAILS_INVALID);
		}
		WealthAccountEntity change = new WealthAccountEntity();
		change.setUserId(paginationDto.getUserId());
		change.setId(account.getId());
		change.setBankName(institution);
		change.setAccountName(name);
		change.setMaskedIdentifier(masked.isEmpty() ? null : masked);
		WealthAccountEntity saved = wealthAccountDao.updateDetails(change);
		if (saved == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		evictAccountViews(change.getUserId());
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INVESTMENTS, change.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return toAccount(saved, subtype, null);
	}

	// What a user's own change to an account can alter: the overview, the card payment alerts and the interest view (the last two are kept for hours).
	private void evictAccountViews(String userId) {
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ALERTS, userId);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INTEREST, userId);
	}

	private static String clean(String value, int max) {
		return value == null ? "" : value.trim().length() > max ? value.trim().substring(0, max) : value.trim();
	}

	// The key that makes the same institution, type, name and number one account: lower-case words joined with dashes, as the old app wrote it.
	private static String accountKey(String institution, String subtype, String name, String masked) {
		return java.util.stream.Stream.of(slug(institution), subtype, slug(name), slug(masked)).filter(part -> !part.isEmpty()).collect(java.util.stream.Collectors.joining("-"));
	}

	private static String slug(String value) {
		return value.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
	}

	// Principal above 0, maturity after booking, and only the allowed payout and compounding words.
	private static boolean validTerms(FdTermsDto terms) {
		return (terms.getPrincipal() == null || terms.getPrincipal().signum() > 0)
				&& (terms.getBookedOn() == null || terms.getMaturityOn() == null || terms.getMaturityOn().after(terms.getBookedOn()))
				&& (terms.getPayout() == null || WealthServiceConstants.FD_PAYOUTS.contains(terms.getPayout()))
				&& (terms.getCompounding() == null || WealthServiceConstants.FD_COMPOUNDING.contains(terms.getCompounding()));
	}

	@Override
	public AccountDto updateBilling(AccountBillingRequestDto request) {
		String methodName = "updateBilling";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || !isId(request.getAccountId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (!validDay(request.getBillDay()) || !validDay(request.getDueDay())) {
			throw new KarthiException(BaseError.ACCOUNT_BILLING_INVALID);
		}
		PaginationDto paginationDto = caller();
		paginationDto.setId(request.getAccountId());
		WealthAccountEntity account = wealthAccountDao.findById(paginationDto);
		if (account == null || !WealthServiceConstants.ACCOUNT_ACTIVE.equals(account.getStatus())) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		WealthAccountSubtypeEntity subtype = subtypesByCode().get(account.getSubtypeCode());
		if (subtype == null || !WealthServiceConstants.CATEGORY_LIABILITY.equals(subtype.getCategory())) {
			throw new KarthiException(BaseError.ACCOUNT_BILLING_INVALID);
		}
		WealthAccountEntity change = new WealthAccountEntity();
		change.setUserId(paginationDto.getUserId());
		change.setId(account.getId());
		change.setBillDay(request.getBillDay());
		change.setDueDay(request.getDueDay());
		WealthAccountEntity saved = wealthAccountDao.updateBilling(change);
		if (saved == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		evictAccountViews(change.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return toAccount(saved, subtype, null);
	}

	private static boolean validDay(Integer day) {
		return day == null || (day >= 1 && day <= WealthServiceConstants.BILLING_DAY_MAX);
	}

	@Override
	public AccountDto updateCard(AccountCardRequestDto request) {
		String methodName = "updateCard";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || !isId(request.getAccountId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (!validAmount(request.getCreditLimit()) || !validAmount(request.getBilledAmount()) || !validAmount(request.getUnbilledAmount())) {
			throw new KarthiException(BaseError.ACCOUNT_CARD_INVALID);
		}
		PaginationDto paginationDto = caller();
		paginationDto.setId(request.getAccountId());
		WealthAccountEntity account = wealthAccountDao.findById(paginationDto);
		if (account == null || !WealthServiceConstants.ACCOUNT_ACTIVE.equals(account.getStatus())) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		if (!WealthServiceConstants.SUBTYPE_CREDIT_CARD.equals(account.getSubtypeCode())) {
			throw new KarthiException(BaseError.ACCOUNT_CARD_INVALID);
		}
		WealthAccountEntity change = new WealthAccountEntity();
		change.setUserId(paginationDto.getUserId());
		change.setId(account.getId());
		change.setCreditLimit(request.getCreditLimit());
		change.setBilledAmount(request.getBilledAmount());
		change.setUnbilledAmount(request.getUnbilledAmount());
		WealthAccountEntity saved = wealthAccountDao.updateCard(change);
		if (saved == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		evictAccountViews(change.getUserId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName);
		return toAccount(saved, subtypesByCode().get(saved.getSubtypeCode()), null);
	}

	// An amount is empty (cleared), or 0 up to the largest the screen takes.
	private static boolean validAmount(BigDecimal amount) {
		return amount == null || (amount.signum() >= 0 && amount.compareTo(BigDecimal.valueOf(WealthServiceConstants.CARD_AMOUNT_MAX)) <= 0);
	}

	@Override
	public AccountDetailDto detail(IdRequestDto request) {
		String methodName = "detail";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		PaginationDto paginationDto = caller();
		paginationDto.setId(request == null ? null : request.getId());
		if (!isId(paginationDto.getId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		WealthAccountEntity entity = wealthAccountDao.findById(paginationDto);
		if (entity == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		paginationDto.setPageSize(WealthServiceConstants.BALANCE_HISTORY_ROWS);
		List<WealthAccountBalanceEntity> history = wealthAccountBalanceDao.findHistory(paginationDto);
		AccountDetailDto detail = new AccountDetailDto();
		WealthAccountSubtypeEntity subtype = subtypesByCode().get(entity.getSubtypeCode());
		// the same balance as the list shows: the latest saved one plus the transactions dated after it (an account with no row in the latest view keeps its newest history row)
		WealthAccountBalanceEntity current = latestWithMoves(paginationDto).get(entity.getId());
		detail.setAccount(toAccount(entity, subtype, valued(subtype, holdingValues(paginationDto).get(entity.getId()), current != null ? current : history.isEmpty() ? null : history.get(0))));
		detail.setBalances(GenericAssembler.toDTOList(history, AccountBalanceDto.class));
		detail.setSplits(buildSplits(paginationDto));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | balances=" + history.size());
		return detail;
	}

	@Override
	public List<AccountSubtypeDto> subtypes() {
		String methodName = "subtypes";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		// the account types are a small table that hardly ever changes: one copy for everyone, kept for an hour
		List<AccountSubtypeDto> result = nexusReadService.rememberShared(WealthServiceConstants.NEXUS_READ_SUBTYPES, "", Duration.ofSeconds(WealthServiceConstants.NEXUS_MEMO_SUBTYPES_SECONDS),
				new TypeReference<List<AccountSubtypeDto>>() {
				}, () -> GenericAssembler.toDTOList(wealthAccountDao.findAllSubtypes(), AccountSubtypeDto.class));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + result.size());
		return result;
	}

	@Override
	public List<AccountSplitDto> splits(AccountIdRequestDto request) {
		String methodName = "splits";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		PaginationDto paginationDto = caller();
		paginationDto.setId(request == null ? null : request.getAccountId());
		if (!isId(paginationDto.getId())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		if (wealthAccountDao.findById(paginationDto) == null) {
			throw new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND);
		}
		List<AccountSplitDto> result = buildSplits(paginationDto);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + result.size());
		return result;
	}

	// A malformed id is refused here; the database would otherwise fail the UUID cast.
	private boolean isId(String id) {
		return id != null && ID_SHAPE.matcher(id).matches();
	}

	private PaginationDto caller() {
		PaginationDto paginationDto = new PaginationDto();
		paginationDto.setUserId(RequestHeaderUtil.getUserId());
		return paginationDto;
	}

	private Map<String, WealthAccountSubtypeEntity> subtypesByCode() {
		Map<String, WealthAccountSubtypeEntity> byCode = new HashMap<>();
		for (WealthAccountSubtypeEntity subtype : wealthAccountDao.findAllSubtypes()) {
			byCode.put(subtype.getCode(), subtype);
		}
		return byCode;
	}

	// The market value of the holdings (quantity x latest price) by account; shown as an estimate because prices move.
	private Map<String, WealthAccountBalanceEntity> holdingValues(PaginationDto paginationDto) {
		Map<String, WealthAccountBalanceEntity> held = new HashMap<>();
		for (WealthAccountBalanceEntity value : wealthInvestmentDao.findHoldingValuesByUser(paginationDto)) {
			value.setStatus(WealthServiceConstants.BALANCE_ESTIMATED);
			held.put(value.getAccountId(), value);
		}
		return held;
	}

	// An account valued by holdings (demat, funds, gold) shows its holdings value, or none while it has no priced holding; its own balance rows are not its value (Angel One's cash is
	// kept there). Every other account shows its latest balance.
	private WealthAccountBalanceEntity valued(WealthAccountSubtypeEntity subtype, WealthAccountBalanceEntity held, WealthAccountBalanceEntity balance) {
		return holdingsValued(subtype) ? held : balance;
	}

	private boolean holdingsValued(WealthAccountSubtypeEntity subtype) {
		return subtype != null && WealthServiceConstants.VALUATION_HOLDINGS.equals(subtype.getValuation());
	}

	// What an account adds to the totals: a rupee account its balance; a holdings account in another currency its holdings at the stored exchange rate; any other foreign account nothing.
	private BigDecimal rupees(AccountDto account, WealthAccountSubtypeEntity subtype, WealthAccountBalanceEntity value) {
		if (WealthServiceConstants.CURRENCY_INR.equals(account.getCurrency())) {
			return account.getBalance();
		}
		return value != null && holdingsValued(subtype) ? value.getBalance() : null;
	}

	private AccountDto toAccount(WealthAccountEntity entity, WealthAccountSubtypeEntity subtype, WealthAccountBalanceEntity balance) {
		AccountDto dto = GenericAssembler.toDTO(entity, AccountDto.class);
		dto.setCategory(subtype == null ? null : subtype.getCategory());
		LocalDate today = LocalDate.now(ZoneId.of(WealthServiceConstants.BROKER_ZONE));
		dto.setNextBillOn(nextOccurrence(entity.getBillDay(), today));
		dto.setNextDueOn(nextOccurrence(entity.getDueDay(), today));
		if (balance != null) {
			// A holdings account in another currency shows its own currency's figure; the rupee figure only goes into the totals.
			dto.setBalance(holdingsValued(subtype) && !WealthServiceConstants.CURRENCY_INR.equals(entity.getCurrency()) ? balance.getNativeBalance() : balance.getBalance());
			dto.setBalanceAsOf(balance.getAsOf());
			dto.setBalanceStatus(balance.getStatus());
		}
		rollCard(entity, dto, today);
		return dto;
	}

	// A credit card's billed and unbilled amounts, worked out for today from the day the owner set them: spends since add to the unbilled amount, payments reduce the billed amount, and on each bill day the unbilled
	// amount moves into the billed amount (the amount to pay). The stored amounts stay as they were set.
	private void rollCard(WealthAccountEntity entity, AccountDto dto, LocalDate today) {
		CardCycle.Amounts rolled = rolledAmounts(entity, today);
		if (rolled != null) {
			dto.setBilledAmount(rolled.billed());
			dto.setUnbilledAmount(rolled.unbilled());
			dto.setCardAmountsRolled(true);
		}
	}

	// The rolled amounts of a card, or null when nothing has changed since they were set (or none were set).
	private CardCycle.Amounts rolledAmounts(WealthAccountEntity entity, LocalDate today) {
		return rolledAmounts(wealthAccountDao, entity, today);
	}

	// The same for any caller (the payment alerts use it): payments and bill days since the card's amounts were set.
	static CardCycle.Amounts rolledAmounts(IfWealthAccountDao wealthAccountDao, WealthAccountEntity entity, LocalDate today) {
		if (!WealthServiceConstants.SUBTYPE_CREDIT_CARD.equals(entity.getSubtypeCode()) || entity.getCardAmountsAsOf() == null || entity.getUserId() == null
				|| (entity.getBilledAmount() == null && entity.getUnbilledAmount() == null)) {
			return null;
		}
		LocalDate setDay = entity.getCardAmountsAsOf().toInstant().atZone(ZoneId.of(WealthServiceConstants.BROKER_ZONE)).toLocalDate();
		if (!today.isAfter(setDay)) {
			return null;
		}
		java.util.Map<LocalDate, CardCycle.Day> days = new java.util.HashMap<>();
		for (WealthCardDayEntity day : wealthAccountDao.findCardDays(entity.getUserId(), entity.getId(), setDay.plusDays(1).toString())) {
			days.put(LocalDate.parse(day.getDay()), new CardCycle.Day(day.getSpent(), day.getPaid()));
		}
		CardCycle.Amounts rolled = CardCycle.roll(entity.getBilledAmount(), entity.getUnbilledAmount(), setDay, today, entity.getBillDay(), days);
		return rolled.rolled() ? rolled : null;
	}

	// What the card still has to spend: the limit less billed and unbilled (rolled to today), never below zero. Null when the card or its limit is not usable.
	private BigDecimal cardAvailable(String cardId, LocalDate today) {
		PaginationDto cardRequest = caller();
		cardRequest.setId(cardId);
		WealthAccountEntity card = isId(cardId) ? wealthAccountDao.findById(cardRequest) : null;
		if (card == null || !WealthServiceConstants.SUBTYPE_CREDIT_CARD.equals(card.getSubtypeCode()) || card.getCreditLimit() == null) {
			return null;
		}
		CardCycle.Amounts rolled = rolledAmounts(card, today);
		BigDecimal billed = rolled != null ? rolled.billed() : card.getBilledAmount();
		BigDecimal unbilled = rolled != null ? rolled.unbilled() : card.getUnbilledAmount();
		BigDecimal owed = (billed == null ? BigDecimal.ZERO : billed).add(unbilled == null ? BigDecimal.ZERO : unbilled);
		return card.getCreditLimit().subtract(owed).max(BigDecimal.ZERO);
	}

	// The next date (today counts) of a day of the month, YYYY-MM-DD; in a month with fewer days, its last day. Empty when no day is set.
	static String nextOccurrence(Integer day, LocalDate today) {
		if (day == null || day < 1 || day > 31) {
			return null;
		}
		LocalDate here = today.withDayOfMonth(Math.min(day, today.lengthOfMonth()));
		if (!here.isBefore(today)) {
			return here.toString();
		}
		LocalDate next = today.withDayOfMonth(1).plusMonths(1);
		return next.withDayOfMonth(Math.min(day, next.lengthOfMonth())).toString();
	}

	private BankDto newBank(String name) {
		BankDto bank = new BankDto();
		bank.setName(name);
		bank.setTotals(emptyTotals());
		bank.setAccounts(new ArrayList<>());
		return bank;
	}

	private AccountTotalsDto emptyTotals() {
		AccountTotalsDto totals = new AccountTotalsDto();
		totals.setCasa(BigDecimal.ZERO);
		totals.setInvestment(BigDecimal.ZERO);
		totals.setLiability(BigDecimal.ZERO);
		totals.setNetWorth(BigDecimal.ZERO);
		totals.setBilled(BigDecimal.ZERO);
		totals.setUnbilled(BigDecimal.ZERO);
		return totals;
	}

	// In rupees (see rupees); a balance waiting for reconciliation is left out; a holdings account counts at the market value of its holdings.
	private void add(AccountTotalsDto totals, AccountDto account, BigDecimal rupees) {
		// What a credit card is billed and not yet billed counts whatever its balance is (a card with no balance recorded still owes its bill).
		if (WealthServiceConstants.SUBTYPE_CREDIT_CARD.equals(account.getSubtypeCode()) && WealthServiceConstants.CURRENCY_INR.equals(account.getCurrency())) {
			if (account.getBilledAmount() != null) {
				totals.setBilled(totals.getBilled().add(account.getBilledAmount()));
			}
			if (account.getUnbilledAmount() != null) {
				totals.setUnbilled(totals.getUnbilled().add(account.getUnbilledAmount()));
			}
		}
		if (rupees == null || WealthServiceConstants.BALANCE_PENDING_RECONCILIATION.equals(account.getBalanceStatus())) {
			return;
		}
		if (WealthServiceConstants.CATEGORY_CASA.equals(account.getCategory())) {
			totals.setCasa(totals.getCasa().add(rupees));
		} else if (WealthServiceConstants.CATEGORY_INVESTMENT.equals(account.getCategory())) {
			totals.setInvestment(totals.getInvestment().add(rupees));
		} else if (WealthServiceConstants.CATEGORY_LIABILITY.equals(account.getCategory())) {
			totals.setLiability(totals.getLiability().add(rupees));
		}
	}

	private void close(AccountTotalsDto totals) {
		totals.setNetWorth(totals.getCasa().add(totals.getInvestment()).subtract(totals.getLiability()));
	}

	// Estimated balance = the latest saved split balance plus the moves made after it; interest shares come with the interest module.
	private List<AccountSplitDto> buildSplits(PaginationDto paginationDto) {
		List<WealthAccountSplitEntity> splits = wealthAccountSplitDao.findByAccount(paginationDto);
		if (splits.isEmpty()) {
			return new ArrayList<>();
		}
		Map<String, WealthAccountSplitBalanceEntity> base = new HashMap<>();
		for (WealthAccountSplitBalanceEntity balance : wealthAccountSplitDao.findLatestBalancesByAccount(paginationDto)) {
			base.put(balance.getSplitId(), balance);
		}
		Map<String, List<WealthAccountSplitMoveEntity>> moves = new HashMap<>();
		for (WealthAccountSplitMoveEntity move : wealthAccountSplitDao.findMovesByAccount(paginationDto)) {
			moves.computeIfAbsent(move.getSplitId(), id -> new ArrayList<>()).add(move);
		}
		List<AccountSplitDto> result = new ArrayList<>();
		for (WealthAccountSplitEntity split : splits) {
			AccountSplitDto dto = GenericAssembler.toDTO(split, AccountSplitDto.class);
			WealthAccountSplitBalanceEntity saved = base.get(split.getId());
			List<WealthAccountSplitMoveEntity> mine = moves.getOrDefault(split.getId(), List.of());
			BigDecimal moved = BigDecimal.ZERO;
			boolean movedAfter = false;
			for (WealthAccountSplitMoveEntity move : mine) {
				if (saved == null || saved.getAsOf() == null || move.getOccurredAt().after(saved.getAsOf())) {
					moved = moved.add(move.getAmount());
					movedAfter = true;
				}
			}
			if (saved != null || movedAfter) {
				BigDecimal start = saved == null ? BigDecimal.ZERO : saved.getBalance();
				dto.setEstimatedBalance(start.add(moved));
			}
			dto.setBalanceStatus(movedAfter ? WealthServiceConstants.BALANCE_ESTIMATED : saved == null ? null : saved.getStatus());
			dto.setBalanceAsOf(saved == null ? null : saved.getAsOf());
			dto.setMoves(GenericAssembler.toDTOList(mine, SplitMoveDto.class));
			result.add(dto);
		}
		return result;
	}
}

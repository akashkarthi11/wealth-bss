package com.wealth.bss.serviceimplement;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthCategoryRuleDao;
import com.wealth.bss.common.model.entity.WealthCategoryRuleEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.config.PayeeKey;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfCategoryRulesService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.IdRequestDto;
import com.wealth.common.model.dto.transaction.CategoryNameDto;
import com.wealth.common.model.dto.transaction.CategoryRenameRequestDto;
import com.wealth.common.model.dto.transaction.CategoryRuleDto;
import com.wealth.common.model.dto.transaction.CategoryRuleListDto;
import com.wealth.common.model.dto.transaction.CategorySetRequestDto;
import com.wealth.common.model.dto.transaction.CategorySetResultDto;
import com.wealth.common.model.dto.transaction.CategorySimilarDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class CategoryRulesServiceImple implements IfCategoryRulesService {

	private static final KarthiLogger LOGGER = new KarthiLogger(CategoryRulesServiceImple.class);
	private static final Pattern ID_SHAPE = Pattern.compile("^[0-9a-fA-F-]{36}$");
	private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");
	// Categories another ledger points at (lending, interest, rewards, own transfers, loans and cards): they are neither changed nor given.
	private static final List<String> LOCKED = List.of("Lend repayment", "Interest", "Cashback", "Credit card cashback", "Self transfer", "Loan repayment", "Credit card repayment");
	private static final int PAST_MAX = 5000;

	private final IfWealthCategoryRuleDao ruleDao;
	private final IfNexusReadService nexusReadService;

	public CategoryRulesServiceImple(IfWealthCategoryRuleDao ruleDao, IfNexusReadService nexusReadService) {
		this.ruleDao = ruleDao;
		this.nexusReadService = nexusReadService;
	}

	@Override
	public CategorySimilarDto similar(CategorySetRequestDto request) {
		String methodName = "similar";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		WealthTransactionEntity own = own(userId, request);
		String asked = request.getCategory() == null ? "" : request.getCategory().trim();
		CategorySimilarDto result = new CategorySimilarDto();
		String payee = PayeeKey.of(own.getDescription());
		result.setPayee(payee);
		result.setLocked(LOCKED.contains(own.getCategory()));
		if (payee != null) {
			result.setRuleCategory(ruleDao.findRuleCategory(userId, payee, PayeeKey.ruleKind(own.getKind())));
			result.setCount(earlier(userId, own, payee, asked, kindFor(userId, own, request, asked)).size());
		}
		if (!result.isLocked()) {
			for (CategoryNameDto name : ruleDao.findCategoryNames(userId, kindsLike(own.getKind()))) {
				if (!lockedName(name.getName())) {
					result.getNames().add(name);
				}
			}
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | count=" + result.getCount());
		return result;
	}

	@Override
	public CategorySetResultDto set(CategorySetRequestDto request) {
		String methodName = "set";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		WealthTransactionEntity own = own(userId, request);
		String category = request.getCategory() == null ? "" : request.getCategory().trim();
		if (category.isEmpty() || category.length() > WealthServiceConstants.TRANSACTION_CATEGORY_MAX_LENGTH || CONTROL.matcher(category).find() || LOCKED.contains(category)
				|| LOCKED.contains(own.getCategory())) {
			throw new KarthiException(BaseError.TRANSACTION_INVALID);
		}
		String toKind = kindFor(userId, own, request, category);
		String payee = PayeeKey.of(own.getDescription());
		List<String> ids = new ArrayList<>(List.of(own.getId()));
		if (request.isAlsoPast() && payee != null) {
			earlier(userId, own, payee, category, toKind).forEach(row -> ids.add(row.getId()));
		}
		boolean rule = request.isMakeRule() && payee != null;
		ruleDao.saveCategory(WealthServiceConstants.ACTOR_OWNER, userId, category, toKind, ids, rule ? payee : null, PayeeKey.ruleKind(own.getKind()));
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
		CategorySetResultDto result = new CategorySetResultDto();
		result.setCategory(category);
		result.setPayee(payee);
		result.setRuleSaved(rule);
		result.setChanged(ids.size() - 1);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | changed=" + ids.size() + " rule=" + rule + " kind=" + toKind);
		return result;
	}

	@Override
	public CategorySetResultDto rename(CategoryRenameRequestDto request) {
		String methodName = "rename";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		String userId = RequestHeaderUtil.getUserId();
		String kind = request == null || request.getKind() == null ? "" : request.getKind().trim();
		String from = request == null || request.getFrom() == null ? "" : request.getFrom().trim();
		String to = request == null || request.getTo() == null ? "" : request.getTo().trim();
		String asked = request == null || request.getToKind() == null ? "" : request.getToKind().trim();
		String toKind = asked.isEmpty() ? kind : asked;
		// A category moves only between the two money-out groups (spending and investments): that changes no balance.
		if (kind.isEmpty() || from.isEmpty() || to.isEmpty() || to.length() > WealthServiceConstants.TRANSACTION_CATEGORY_MAX_LENGTH || CONTROL.matcher(to).find()
				|| lockedName(from) || lockedName(to) || (!toKind.equals(kind) && !(PayeeKey.MONEY_OUT.contains(kind) && PayeeKey.MONEY_OUT.contains(toKind)))) {
			throw new KarthiException(BaseError.TRANSACTION_INVALID);
		}
		// A plain move takes the spelling the other group already uses, so one name does not sit there twice.
		String name = to;
		if (!toKind.equals(kind) && to.equalsIgnoreCase(from)) {
			name = ruleDao.findCategoryNames(userId, List.of(toKind)).stream().map(CategoryNameDto::getName).filter(to::equalsIgnoreCase).findFirst().orElse(to);
		}
		int changed = ruleDao.renameCategory(WealthServiceConstants.ACTOR_OWNER, userId, kind, from, name, toKind, PayeeKey.ruleKind(kind));
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
		CategorySetResultDto result = new CategorySetResultDto();
		result.setCategory(name);
		result.setChanged(changed);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | changed=" + changed + " kind=" + toKind);
		return result;
	}

	private static boolean lockedName(String name) {
		return LOCKED.stream().anyMatch(locked -> locked.equalsIgnoreCase(name));
	}

	@Override
	public CategoryRuleListDto rules() {
		String methodName = "rules";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		CategoryRuleListDto result = new CategoryRuleListDto();
		for (WealthCategoryRuleEntity row : ruleDao.findRules(RequestHeaderUtil.getUserId())) {
			CategoryRuleDto dto = new CategoryRuleDto();
			dto.setId(row.getId());
			dto.setPayee(row.getPayee());
			dto.setKind(row.getKind());
			dto.setCategory(row.getCategory());
			result.getRules().add(dto);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rules=" + result.getRules().size());
		return result;
	}

	@Override
	public Boolean deleteRule(IdRequestDto request) {
		String methodName = "deleteRule";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		boolean removed = ruleDao.deleteRule(WealthServiceConstants.ACTOR_OWNER, RequestHeaderUtil.getUserId(), request.getId());
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | removed=" + removed);
		return removed;
	}

	// The caller's own transaction named in the request.
	private WealthTransactionEntity own(String userId, CategorySetRequestDto request) {
		if (request == null || request.getId() == null || !ID_SHAPE.matcher(request.getId()).matches()) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		WealthTransactionEntity own = ruleDao.findOwnTransaction(userId, request.getId());
		if (own == null) {
			throw new KarthiException(BaseError.TRANSACTION_INVALID);
		}
		return own;
	}

	// The kinds a transaction of this kind can share a category list with: the two money-out kinds go together, any other kind stands alone.
	private static List<String> kindsLike(String kind) {
		return PayeeKey.MONEY_OUT.contains(kind) ? PayeeKey.MONEY_OUT : List.of(kind);
	}

	// The kind the transaction gets with this category. Money going out: the group that was asked for, else the one group that already carries the category, else its own.
	// Any other kind never changes, and asking for another one is refused.
	private String kindFor(String userId, WealthTransactionEntity own, CategorySetRequestDto request, String category) {
		String asked = request.getKind() == null ? "" : request.getKind().trim();
		boolean movable = PayeeKey.MONEY_OUT.contains(own.getKind());
		if (!asked.isEmpty() && !(movable ? PayeeKey.MONEY_OUT.contains(asked) : asked.equals(own.getKind()))) {
			throw new KarthiException(BaseError.TRANSACTION_INVALID);
		}
		if (!movable || category.isEmpty()) {
			return own.getKind();
		}
		if (!asked.isEmpty()) {
			return asked;
		}
		List<String> carrying = ruleDao.findCategoryKinds(userId, category);
		return carrying != null && carrying.size() == 1 && PayeeKey.MONEY_OUT.contains(carrying.get(0)) ? carrying.get(0) : own.getKind();
	}

	// The other transactions of the same payee (both money-out kinds together) whose category is not locked and that are not already in the new category and kind (every one when
	// category is blank), at most PAST_MAX.
	private List<WealthTransactionEntity> earlier(String userId, WealthTransactionEntity own, String payee, String category, String toKind) {
		List<WealthTransactionEntity> found = new ArrayList<>();
		for (String kind : kindsLike(own.getKind())) {
			for (WealthTransactionEntity row : ruleDao.findTransactionsOfKind(userId, kind)) {
				boolean there = category.equals(row.getCategory()) && toKind.equals(row.getKind());
				if (!row.getId().equals(own.getId()) && !LOCKED.contains(row.getCategory()) && !there && payee.equals(PayeeKey.of(row.getDescription()))) {
					found.add(row);
					if (found.size() == PAST_MAX) {
						return found;
					}
				}
			}
		}
		return found;
	}
}

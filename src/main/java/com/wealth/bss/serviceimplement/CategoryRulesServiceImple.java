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
			result.setRuleCategory(ruleDao.findRuleCategory(userId, payee, own.getKind()));
			result.setCount(earlier(userId, own, payee, asked).size());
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
		String payee = PayeeKey.of(own.getDescription());
		List<String> ids = new ArrayList<>(List.of(own.getId()));
		if (request.isAlsoPast() && payee != null) {
			earlier(userId, own, payee, category).forEach(row -> ids.add(row.getId()));
		}
		boolean rule = request.isMakeRule() && payee != null;
		ruleDao.saveCategory(WealthServiceConstants.ACTOR_OWNER, userId, category, ids, rule ? payee : null, own.getKind());
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
		CategorySetResultDto result = new CategorySetResultDto();
		result.setCategory(category);
		result.setPayee(payee);
		result.setRuleSaved(rule);
		result.setChanged(ids.size() - 1);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | changed=" + ids.size() + " rule=" + rule);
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
		if (kind.isEmpty() || from.isEmpty() || to.isEmpty() || to.length() > WealthServiceConstants.TRANSACTION_CATEGORY_MAX_LENGTH || CONTROL.matcher(to).find()
				|| lockedName(from) || lockedName(to)) {
			throw new KarthiException(BaseError.TRANSACTION_INVALID);
		}
		int changed = ruleDao.renameCategory(WealthServiceConstants.ACTOR_OWNER, userId, kind, from, to);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_TRANSACTIONS, userId);
		CategorySetResultDto result = new CategorySetResultDto();
		result.setCategory(to);
		result.setChanged(changed);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | changed=" + changed);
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

	// The other transactions of the same kind and payee whose category is not locked and is not already the new one (every one when category is blank), at most PAST_MAX.
	private List<WealthTransactionEntity> earlier(String userId, WealthTransactionEntity own, String payee, String category) {
		List<WealthTransactionEntity> found = new ArrayList<>();
		for (WealthTransactionEntity row : ruleDao.findTransactionsOfKind(userId, own.getKind())) {
			if (!row.getId().equals(own.getId()) && !LOCKED.contains(row.getCategory()) && !category.equals(row.getCategory()) && payee.equals(PayeeKey.of(row.getDescription()))) {
				found.add(row);
				if (found.size() == PAST_MAX) {
					break;
				}
			}
		}
		return found;
	}
}

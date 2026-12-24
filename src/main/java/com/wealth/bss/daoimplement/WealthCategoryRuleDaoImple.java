package com.wealth.bss.daoimplement;

import java.util.List;

import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.bss.common.model.dao.IfWealthCategoryRuleDao;
import com.wealth.bss.common.model.entity.WealthCategoryRuleEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.query.CategoryQueryConstants;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.transaction.CategoryNameDto;

@Repository
public class WealthCategoryRuleDaoImple extends WealthBaseDaoImple implements IfWealthCategoryRuleDao {

	private static final KarthiLogger LOGGER = new KarthiLogger(WealthCategoryRuleDaoImple.class);

	public WealthCategoryRuleDaoImple(JdbcTemplate jdbcTemplate) {
		super(jdbcTemplate);
	}

	@Override
	public List<WealthCategoryRuleEntity> findRules(String userId) {
		String methodName = "findRules";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthCategoryRuleEntity> rows = jdbcTemplate.query(CategoryQueryConstants.FIND_RULES, new BeanPropertyRowMapper<>(WealthCategoryRuleEntity.class), userId);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	public String findRuleCategory(String userId, String payee, String kind) {
		List<String> rows = jdbcTemplate.queryForList(CategoryQueryConstants.FIND_RULE_CATEGORY, String.class, userId, payee, kind);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public WealthTransactionEntity findOwnTransaction(String userId, String id) {
		List<WealthTransactionEntity> rows = jdbcTemplate.query(CategoryQueryConstants.FIND_OWN_TRANSACTION, new BeanPropertyRowMapper<>(WealthTransactionEntity.class), id, userId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Override
	public List<WealthTransactionEntity> findTransactionsOfKind(String userId, String kind) {
		String methodName = "findTransactionsOfKind";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<WealthTransactionEntity> rows = jdbcTemplate.query(CategoryQueryConstants.FIND_TRANSACTIONS_OF_KIND, new BeanPropertyRowMapper<>(WealthTransactionEntity.class), userId, kind);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	@Transactional
	public void saveCategory(String actor, String userId, String category, String toKind, List<String> ids, String payee, String ruleKind) {
		String methodName = "saveCategory";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(actor);
		for (String id : ids) {
			jdbcTemplate.update(CategoryQueryConstants.SET_CATEGORY, category, toKind, id, userId);
		}
		if (payee != null) {
			jdbcTemplate.update(CategoryQueryConstants.UPSERT_RULE, userId, payee, ruleKind, category);
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | changed=" + ids.size() + " rule=" + (payee != null));
	}

	@Override
	@Transactional
	public int renameCategory(String actor, String userId, String kind, String from, String to, String toKind, String ruleKind) {
		String methodName = "renameCategory";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		setActor(actor);
		int changed = jdbcTemplate.update(CategoryQueryConstants.RENAME_TRANSACTIONS, to, toKind, userId, kind, from, to, toKind);
		jdbcTemplate.update(CategoryQueryConstants.RENAME_RULES, to, userId, ruleKind, from, to);
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | changed=" + changed);
		return changed;
	}

	@Override
	public List<String> findCategoryKinds(String userId, String category) {
		return jdbcTemplate.queryForList(CategoryQueryConstants.FIND_CATEGORY_KINDS, String.class, userId, category);
	}

	@Override
	public List<CategoryNameDto> findCategoryNames(String userId, List<String> kinds) {
		String methodName = "findCategoryNames";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<CategoryNameDto> rows = jdbcTemplate.query(CategoryQueryConstants.FIND_CATEGORY_NAMES, new BeanPropertyRowMapper<>(CategoryNameDto.class), userId, String.join(",", kinds));
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | rows=" + rows.size());
		return rows;
	}

	@Override
	@Transactional
	public boolean deleteRule(String actor, String userId, String id) {
		setActor(actor);
		return jdbcTemplate.update(CategoryQueryConstants.DELETE_RULE, id, userId) > 0;
	}
}

package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthAccountSubtypeEntity;

public interface IfWealthAccountDao {

	// userId is the caller; every account of that user, by bank and name.
	List<WealthAccountEntity> findByUser(PaginationDto paginationDto);

	// userId and id; null when the account is not the caller's.
	WealthAccountEntity findById(PaginationDto paginationDto);

	// The account types, shared by every user.
	List<WealthAccountSubtypeEntity> findAllSubtypes();

	// entity.userId is the owner. Returns null when the account key already exists for that user.
	WealthAccountEntity insert(WealthAccountEntity entity);

	// Only the fixed-deposit columns of the entity are written; a null field keeps the stored value. Returns null when the account is not the owner's.
	WealthAccountEntity updateFdTerms(WealthAccountEntity entity);

	// Only the bank name, account name and masked identifier of the entity are written (the masked identifier may be null). Returns null when the account is not the owner's.
	WealthAccountEntity updateDetails(WealthAccountEntity entity);

	// Only the status of the entity is written (active or closed). Returns null when the account is not the owner's.
	WealthAccountEntity updateStatus(WealthAccountEntity entity);

	// Only the bill day and the due day of the entity are written (a null clears the day). Returns null when the account is not the owner's.
	WealthAccountEntity updateBilling(WealthAccountEntity entity);

	// Only the limit, the billed and the unbilled amount of the entity are written (a null clears one; the set time is now). Returns null when the account is not the owner's.
	WealthAccountEntity updateCard(WealthAccountEntity entity);

	// What each day did to a credit card from a day (YYYY-MM-DD) on: the spent and the paid amount, oldest first.
	List<com.wealth.bss.common.model.entity.WealthCardDayEntity> findCardDays(String userId, String accountId, String fromDay);
}

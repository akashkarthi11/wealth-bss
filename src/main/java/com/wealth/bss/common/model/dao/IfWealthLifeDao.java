package com.wealth.bss.common.model.dao;

import java.sql.Date;
import java.util.List;

import com.wealth.bss.common.model.entity.WealthLifeAnswersEntity;
import com.wealth.bss.common.model.entity.WealthLifePlanEntity;
import com.wealth.bss.common.model.entity.WealthTransactionEntity;

public interface IfWealthLifeDao {

	// The user's rows from `from` on that count as money in or out (no transfers, own payments, copies, dismissed rows or lend repayments), newest first, at most `limit`.
	List<WealthTransactionEntity> findRows(String userId, Date from, int limit);

	// The user's newest plan (made, being made or failed), or null.
	WealthLifePlanEntity findLatest(String userId);

	// A plan still marked as being made after `seconds` is marked failed with the note: the server restarted or the AI never answered.
	void expire(String userId, int seconds, String note);

	// Starts a plan for the user with the figures it is asked from; its id, or null when one is being made already.
	String start(String userId, String facts);

	// Ends a plan that is being made: ready with the answer and the model, or failed with a note. False when it was ended already.
	boolean finish(String id, String status, String plan, String model, String note);

	// The user's saved planner answers, or null.
	WealthLifeAnswersEntity findAnswers(String userId);

	// Saves (replaces) the user's planner answers, JSON text.
	void saveAnswers(String userId, String answers);

	// Deletes the user's planner answers; true when there were some.
	boolean deleteAnswers(String userId);
}

package com.wealth.bss.common.model.dao;

import com.wealth.common.model.dto.jobs.JobProfileDto;

// The Job search answers of one user.
public interface IfWealthJobDao {

	// The saved answers, or null when the user has none.
	JobProfileDto findProfile(String userId);

	void saveProfile(String userId, JobProfileDto profile);

	void deleteProfile(String userId);
}

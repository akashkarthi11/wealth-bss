package com.wealth.bss.serviceinterface;

import java.util.Map;

import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;

// The shots of an AI video: written by the app's AI, changed by the owner, made as clips by laptops.
public interface IfVideoShotService {

	boolean handles(String call);

	// The owner's calls: shots-view, -write, -save, -voice, -start, -stop, -retry, -remake, -rejoin, -clip, -auto. The menu was already checked.
	AiCallResultDto owner(String userId, String call, Map<String, Object> data);

	// For the Videos waiting list, by planned video.
	Map<String, IfWealthVideoShotDao.Brief> briefs(String userId);
}

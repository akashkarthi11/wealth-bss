package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.entity.WealthMoviePartyEntity;
import com.wealth.bss.common.model.entity.WealthMoviePartyMemberEntity;

public interface IfWealthMoviePartyDao {

	// One party by id, or null.
	WealthMoviePartyEntity findParty(String partyId);

	// The open parties this user hosts or is on the allow-list of, newest first.
	List<WealthMoviePartyEntity> findOpenForUser(String userId);

	List<WealthMoviePartyMemberEntity> members(String partyId);

	// Opens a party for the host; returns its id.
	String create(String movieId, String hostId);

	void addMember(String partyId, String userId);

	void markJoined(String partyId, String userId);

	// Closes an open party; false when it was not open.
	boolean close(String partyId);

	// Closes every open party of this host (a host has one at a time).
	void closeOpenOfHost(String hostId);
}

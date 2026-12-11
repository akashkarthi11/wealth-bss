package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One person on a party's allow-list (wealth_movie_party_members); joinedAt is empty until they join.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthMoviePartyMemberEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String partyId;
	private String userId;
	private Timestamp joinedAt;

	@Override
	public String tableName() {
		return "WEALTH_MOVIE_PARTY_MEMBERS";
	}

	@Override
	public String primaryKey() {
		return "PARTY_ID";
	}
}

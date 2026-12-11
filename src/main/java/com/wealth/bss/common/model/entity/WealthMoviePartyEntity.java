package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// A watch party (wealth_movie_parties) with the title of its movie.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthMoviePartyEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String movieId;
	private String movieTitle;
	private String hostId;
	private String status;
	private Timestamp createdAt;

	@Override
	public String tableName() {
		return "WEALTH_MOVIE_PARTIES";
	}

	@Override
	public String primaryKey() {
		return "ID";
	}
}

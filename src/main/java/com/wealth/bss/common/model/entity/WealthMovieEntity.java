package com.wealth.bss.common.model.entity;

import java.sql.Timestamp;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One movie kept on the BSS movie disk (wealth_movies); the file lives in a folder named after the id.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthMovieEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String title;
	private String fileName;
	private String contentType;
	private long sizeBytes;
	private long uploadedBytes;
	private Integer width;
	private Integer height;
	private String videoCodec;
	private String sourceType;
	private String status;
	private String errorText;
	private Timestamp archivedAt;
	private Timestamp createdAt;
	private String ownerId;
	private String ownerName;

	@Override
	public String tableName() {
		return "WEALTH_MOVIES";
	}

	@Override
	public String primaryKey() {
		return "ID";
	}
}

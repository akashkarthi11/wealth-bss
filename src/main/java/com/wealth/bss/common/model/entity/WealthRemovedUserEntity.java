package com.wealth.bss.common.model.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;

// One removed user (table wealth_removed_users). Going in: removedUser and removedBy. Coming back: the row as saved, with its counts.
@Data
@EqualsAndHashCode(callSuper = false)
public class WealthRemovedUserEntity extends GenericEntity {

	private static final long serialVersionUID = 1L;

	private String id;
	private String removedUser;
	private String email;
	private String role;
	private String removedBy;
	private Integer tableCount;
	private Long rowCount;

	@Override
	public String tableName() {
		return "WEALTH_REMOVED_USERS";
	}

	@Override
	public String primaryKey() {
		return "id";
	}
}

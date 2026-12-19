package com.wealth.bss.common.model.dao;

import java.util.List;

import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthUserCredentialEntity;
import com.wealth.bss.common.model.entity.WealthUserEntity;

public interface IfWealthUserDao {

	// Returns null when no row matches the id.
	WealthUserEntity findById(PaginationDto paginationDto);

	// searchText carries the email; returns null when unknown.
	WealthUserCredentialEntity findCredentialByEmail(PaginationDto paginationDto);

	// searchText carries the user id; returns null when unknown.
	WealthUserCredentialEntity findCredentialById(PaginationDto paginationDto);

	// Returns null when the email already exists.
	WealthUserEntity insertUser(WealthUserCredentialEntity credential);

	// Bumps the session version; returns null when the email is unknown.
	WealthUserEntity updatePassword(WealthUserCredentialEntity credential);

	// searchText carries the role; returns a comma-separated menu list, or null when none is saved.
	String findMenusByRole(PaginationDto paginationDto);

	// entity.id and the four profile values (null clears one); returns the user as saved, or null when the id is unknown.
	WealthUserEntity updateProfile(WealthUserEntity entity);

	// Every user, by email: id, email and role only (for the admin's Users screen).
	List<WealthUserEntity> findAll();

	// entity.id and entity.role: sets the role and bumps the session version so the user is signed out and the new menus apply at once.
	// Returns null when the id is unknown.
	WealthUserEntity updateRole(WealthUserEntity entity);

	// entity.id and entity.active: turns the sign-in off or on and bumps the session version. Returns null when the id is unknown.
	WealthUserEntity updateActive(WealthUserEntity entity);
}

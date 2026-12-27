package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthRoleDao;
import com.wealth.bss.common.model.dao.IfWealthSnapshotDao;
import com.wealth.bss.common.model.dao.IfWealthUserDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthRoleMenuEntity;
import com.wealth.bss.common.model.entity.WealthSnapshotEntity;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.admin.RecordsRequestDto;
import com.wealth.common.model.dto.admin.RoleDto;
import com.wealth.common.model.dto.admin.RoleMenusDto;
import com.wealth.common.model.dto.admin.RolesOverviewDto;
import com.wealth.common.model.dto.admin.SnapshotDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class AdminServiceImpleTest {

	private static final String ADMIN_ID = "3f2b8c1e-0a4d-4c55-9d0e-1b6c7a8d9e10";

	private IfRequestContextService context;
	private IfWealthUserDao users;
	private IfWealthRoleDao roles;
	private IfWealthSnapshotDao snapshots;
	private com.wealth.bss.common.model.dao.IfWealthMenuDao menuDao;
	private com.wealth.bss.nexus.service.IfNexusReadService readCache;
	private com.wealth.bss.common.model.dao.IfWealthUserRemovalDao removals;
	private AdminServiceImple service;

	// A small menu table: four entries a role can be given (one is a submenu of banks) and two the admin always has.
	private com.wealth.bss.common.model.entity.WealthMenuEntity entry(String key, String parent, boolean adminOnly, boolean active, int order) {
		com.wealth.bss.common.model.entity.WealthMenuEntity e = new com.wealth.bss.common.model.entity.WealthMenuEntity();
		e.setMenuKey(key);
		e.setParentKey(parent);
		e.setLabel(key);
		e.setRoute("/" + key);
		e.setMenuGroup("Money");
		e.setSortOrder(order);
		e.setAdminOnly(adminOnly);
		e.setActive(active);
		return e;
	}

	private com.wealth.bss.common.model.entity.WealthRoleEntity role(String key, String label, boolean locked) {
		com.wealth.bss.common.model.entity.WealthRoleEntity r = new com.wealth.bss.common.model.entity.WealthRoleEntity();
		r.setRole(key);
		r.setLabel(label);
		r.setLocked(locked);
		return r;
	}

	@BeforeEach
	void setUp() {
		context = mock(IfRequestContextService.class);
		users = mock(IfWealthUserDao.class);
		roles = mock(IfWealthRoleDao.class);
		snapshots = mock(IfWealthSnapshotDao.class);
		menuDao = mock(com.wealth.bss.common.model.dao.IfWealthMenuDao.class);
		when(menuDao.findAll()).thenReturn(List.of(entry("overview", null, false, true, 10), entry("banks", null, false, true, 20),
				entry("banks-statements", "banks", false, false, 25), entry("investments", null, false, false, 30), entry("records", null, true, true, 40),
				entry("settings", null, true, true, 50), entry("settings-menus", "settings", true, true, 60)));
		when(roles.findAllRoles()).thenReturn(List.of(role("admin", "Admin", true), role("user", "User", false), role("family", "Family", false)));
		readCache = mock(com.wealth.bss.nexus.service.IfNexusReadService.class);
		removals = mock(com.wealth.bss.common.model.dao.IfWealthUserRemovalDao.class);
		service = new AdminServiceImple(context, users, roles, snapshots, menuDao, readCache, removals);
		RequestHeaderUtil.setUserId(ADMIN_ID);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private String codeOf(Runnable call) {
		return assertThrows(KarthiException.class, call::run).getMessage();
	}

	private RoleMenusDto menus(String role, String... keys) {
		RoleMenusDto r = new RoleMenusDto();
		r.setRole(role);
		r.setMenus(keys == null ? null : List.of(keys));
		return r;
	}

	@Test
	void everyActionIsAdminOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::rolesOverview));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.updateRoleMenus(menus("user", "overview"))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.listRecords(null)));
		verify(roles, never()).saveMenus(any());
	}

	@Test
	void overviewListsEveryMenuFromTheTableWithSubmenusUnderTheirMenuAndMarksAdminOnlyOnes() {
		when(roles.countUsersByRole(any())).thenReturn(2L);
		when(users.findMenusByRole(any())).thenReturn("overview,banks,unknown-key");

		RolesOverviewDto overview = service.rolesOverview();

		assertEquals(List.of("overview", "banks", "banks-statements", "investments", "records", "settings", "settings-menus"), overview.getMenus().stream().map(m -> m.getKey()).toList());
		assertEquals(List.of(false, false, false, false, true, true, true), overview.getMenus().stream().map(m -> m.isAdminOnly()).toList());
		assertEquals("banks", overview.getMenus().get(2).getParentKey());
		assertTrue(!overview.getMenus().get(2).isActive() && overview.getMenus().get(0).isActive());
		assertEquals(List.of("admin", "user", "family"), overview.getRoles().stream().map(r -> r.getRole()).toList());
		assertEquals("Family", overview.getRoles().get(2).getLabel());
		RoleDto admin = overview.getRoles().get(0);
		RoleDto user = overview.getRoles().get(1);
		assertTrue(admin.isLocked());
		assertTrue(admin.getMenus().isEmpty());
		assertEquals(2, admin.getUsers());
		assertEquals(List.of("overview", "banks"), user.getMenus());
	}

	@Test
	void aRoleWithNothingSavedSeesEveryMenu() {
		when(users.findMenusByRole(any())).thenReturn(null);
		assertEquals(List.of("overview", "banks", "banks-statements", "investments"), service.rolesOverview().getRoles().get(1).getMenus());
	}

	@Test
	void updateSavesTheKnownMenusInMenuOrderAndRecordsTheEditor() {
		RoleMenusDto saved = service.updateRoleMenus(menus("user", "banks", "overview", "banks"));

		assertEquals(List.of("overview", "banks"), saved.getMenus());
		ArgumentCaptor<WealthRoleMenuEntity> entity = ArgumentCaptor.forClass(WealthRoleMenuEntity.class);
		verify(roles).saveMenus(entity.capture());
		assertEquals("overview,banks", entity.getValue().getMenus());
		assertEquals("user", entity.getValue().getRole());
		assertEquals(ADMIN_ID, entity.getValue().getUpdatedBy());
	}

	@Test
	void updateRefusesTheAdminRoleAnUnknownRoleNoMenusAndAnUnknownMenu() {
		assertEquals(BaseError.ROLE_LOCKED, codeOf(() -> service.updateRoleMenus(menus("admin", "overview"))));
		assertEquals(BaseError.UNKNOWN_ROLE, codeOf(() -> service.updateRoleMenus(menus("guest", "overview"))));
		assertEquals(BaseError.CHOOSE_A_MENU, codeOf(() -> service.updateRoleMenus(menus("user"))));
		assertEquals(BaseError.CHOOSE_A_MENU, codeOf(() -> service.updateRoleMenus(menus("user", (String[]) null))));
		assertEquals(BaseError.UNKNOWN_MENU, codeOf(() -> service.updateRoleMenus(menus("user", "overview", "secrets"))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.updateRoleMenus(null)));
		verify(roles, never()).saveMenus(any());
	}

	@Test
	void anyRoleCanBeGivenTheEntriesFlaggedAdminOnlyAndTheirSubmenusNeedTheirMenu() {
		RoleMenusDto saved = service.updateRoleMenus(menus("family", "settings-menus", "overview", "records", "settings"));

		assertEquals(List.of("overview", "records", "settings", "settings-menus"), saved.getMenus(), "saved in the order of the menu list");
		ArgumentCaptor<WealthRoleMenuEntity> entity = ArgumentCaptor.forClass(WealthRoleMenuEntity.class);
		verify(roles).saveMenus(entity.capture());
		assertEquals("overview,records,settings,settings-menus", entity.getValue().getMenus());
		assertEquals(BaseError.MENU_NEEDS_PARENT, codeOf(() -> service.updateRoleMenus(menus("family", "overview", "settings-menus"))), "a submenu still needs its menu");
	}

	@Test
	void theOverviewStillFlagsAdminOnlyEntriesAndALockedAdminRoleHasNoList() {
		when(roles.countUsersByRole(any())).thenReturn(1L);
		when(users.findMenusByRole(any())).thenReturn("overview,records,settings,settings-menus");

		RolesOverviewDto overview = service.rolesOverview();

		assertEquals(List.of("overview", "records", "settings", "settings-menus"), overview.getRoles().get(1).getMenus(), "a saved admin-only entry is kept for the role");
		assertEquals(true, overview.getMenus().get(4).isAdminOnly(), "the flag only means off by default");
	}

	@Test
	void onlyAnAdminCanMakeAnAdminOrChangeOneEvenForARoleThatHoldsTheUsersScreen() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();
		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user"));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.setUserRole(roleChange(OTHER_ID, "admin"))), "making an admin");

		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "admin"));
		when(roles.countUsersByRole(any())).thenReturn(2L);
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.setUserRole(roleChange(OTHER_ID, "user"))), "changing an admin");
		verify(users, never()).updateRole(any());

		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user"));
		when(users.updateRole(any())).thenReturn(user(OTHER_ID, "b@example.com", "family"));
		assertEquals("family", service.setUserRole(roleChange(OTHER_ID, "family")).getRole(), "any other change is allowed");
	}

	private void callerHasRole(String role) {
		com.wealth.common.model.dto.ThreadLocalDto caller = new com.wealth.common.model.dto.ThreadLocalDto();
		caller.setUserId(ADMIN_ID);
		caller.setRole(role);
		when(context.getRequestHeaderCache(ADMIN_ID)).thenReturn(caller);
	}

	@Test
	void aNonAdminCannotEditTheirOwnRolesMenusButAnAdminCan() {
		callerHasRole("family");
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.updateRoleMenus(menus("family", "overview"))));
		verify(roles, never()).saveMenus(any());

		org.mockito.Mockito.doNothing().when(context).requireAdmin();
		assertEquals(List.of("overview"), service.updateRoleMenus(menus("family", "overview")).getMenus());
		verify(roles).saveMenus(any());
	}

	@Test
	void aNonAdminCanEditAnotherRoleButCannotNewlyGiveAnAdminOnlyEntry() {
		callerHasRole("family");
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();
		assertEquals(List.of("overview", "banks"), service.updateRoleMenus(menus("user", "overview", "banks")).getMenus());

		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.updateRoleMenus(menus("user", "overview", "records"))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.updateRoleMenus(menus("user", "overview", "settings", "settings-menus"))));
		verify(roles, org.mockito.Mockito.times(1)).saveMenus(any());

		when(users.findMenusByRole(any())).thenReturn("overview,records");
		assertEquals(List.of("overview", "records"), service.updateRoleMenus(menus("user", "overview", "records")).getMenus(), "an entry the role already has is not a new grant");
	}

	@Test
	void anAdminCanGiveAnAdminOnlyEntry() {
		callerHasRole("admin");
		assertEquals(List.of("overview", "records"), service.updateRoleMenus(menus("user", "overview", "records")).getMenus());
		verify(context).requireAdmin();
	}

	@Test
	void aSubmenuCanBeGivenOnlyTogetherWithItsMenu() {
		assertEquals(BaseError.MENU_NEEDS_PARENT, codeOf(() -> service.updateRoleMenus(menus("user", "overview", "banks-statements"))));
		verify(roles, never()).saveMenus(any());

		RoleMenusDto saved = service.updateRoleMenus(menus("user", "banks-statements", "banks"));
		assertEquals(List.of("banks", "banks-statements"), saved.getMenus());
	}

	@Test
	void menusCanBeChosenForAnyUnlockedRoleThatExists() {
		RoleMenusDto saved = service.updateRoleMenus(menus("family", "overview", "banks"));
		assertEquals(List.of("overview", "banks"), saved.getMenus());
		assertEquals(BaseError.UNKNOWN_ROLE, codeOf(() -> service.updateRoleMenus(menus("ghost", "overview"))));
		assertEquals(BaseError.ROLE_LOCKED, codeOf(() -> service.updateRoleMenus(menus("admin", "overview"))));
	}

	private com.wealth.common.model.dto.admin.RoleCreateRequestDto named(String label) {
		com.wealth.common.model.dto.admin.RoleCreateRequestDto r = new com.wealth.common.model.dto.admin.RoleCreateRequestDto();
		r.setLabel(label);
		return r;
	}

	@Test
	void aNewRoleGetsAKeyFromItsNameStartsWithOverviewOnlyAndIsRefusedWhenTheNameIsBadOrTaken() {
		when(roles.insertRole(any())).thenAnswer(i -> i.getArgument(0));

		RoleDto created = service.createRole(named("  Family Members! "));

		assertEquals("family-members", created.getRole());
		assertEquals("Family Members!", created.getLabel());
		assertEquals(List.of("overview"), created.getMenus());
		assertTrue(!created.isLocked());
		ArgumentCaptor<WealthRoleMenuEntity> menusSaved = ArgumentCaptor.forClass(WealthRoleMenuEntity.class);
		verify(roles).saveMenus(menusSaved.capture());
		assertEquals("family-members", menusSaved.getValue().getRole());
		assertEquals("overview", menusSaved.getValue().getMenus());

		for (String bad : new String[] { null, "", "   ", "!", "x", "a".repeat(41) }) {
			assertEquals(BaseError.ROLE_NAME_INVALID, codeOf(() -> service.createRole(named(bad))), String.valueOf(bad));
		}
		assertEquals(BaseError.ROLE_NAME_INVALID, codeOf(() -> service.createRole(null)));

		when(roles.insertRole(any())).thenReturn(null);
		assertEquals(BaseError.ROLE_EXISTS, codeOf(() -> service.createRole(named("User"))));
	}

	@Test
	void addRoleAndTheUsersActionsAreAdminOnly() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireMenu(org.mockito.ArgumentMatchers.anyString());
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.createRole(named("Family"))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(service::listUsers));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.setUserRole(roleChange("3f2b8c1e-0a4d-4c55-9d0e-1b6c7a8d9e11", "user"))));
		verify(roles, never()).insertRole(any());
		verify(users, never()).updateRole(any());
	}

	private static final String OTHER_ID = "3f2b8c1e-0a4d-4c55-9d0e-1b6c7a8d9e11";

	private com.wealth.common.model.dto.admin.UserRoleRequestDto roleChange(String userId, String role) {
		com.wealth.common.model.dto.admin.UserRoleRequestDto r = new com.wealth.common.model.dto.admin.UserRoleRequestDto();
		r.setUserId(userId);
		r.setRole(role);
		return r;
	}

	private com.wealth.bss.common.model.entity.WealthUserEntity user(String id, String email, String role) {
		com.wealth.bss.common.model.entity.WealthUserEntity u = new com.wealth.bss.common.model.entity.WealthUserEntity();
		u.setId(id);
		u.setEmail(email);
		u.setRole(role);
		return u;
	}

	@Test
	void theUsersListShowsEmailAndRoleOnly() {
		when(users.findAll()).thenReturn(List.of(user(ADMIN_ID, "a@example.com", "admin"), user(OTHER_ID, "b@example.com", "user")));
		List<com.wealth.common.model.dto.admin.UserAccessDto> list = service.listUsers();
		assertEquals(List.of("a@example.com", "b@example.com"), list.stream().map(u -> u.getEmail()).toList());
		assertEquals(List.of("admin", "user"), list.stream().map(u -> u.getRole()).toList());
	}

	@Test
	void aUsersRoleIsChangedAndTheyAreSignedOut() {
		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user"));
		when(users.updateRole(any())).thenReturn(user(OTHER_ID, "b@example.com", "family"));

		com.wealth.common.model.dto.admin.UserAccessDto saved = service.setUserRole(roleChange(OTHER_ID, "family"));

		assertEquals("family", saved.getRole());
		ArgumentCaptor<com.wealth.bss.common.model.entity.WealthUserEntity> change = ArgumentCaptor.forClass(com.wealth.bss.common.model.entity.WealthUserEntity.class);
		verify(users).updateRole(change.capture());
		assertEquals(OTHER_ID, change.getValue().getId());
		assertEquals("family", change.getValue().getRole());
		verify(context).evict(OTHER_ID);
	}

	@Test
	void roleChangesAreRefusedForYourselfTheLastAdminUnknownRolesAndBadIds() {
		assertEquals(BaseError.OWN_ROLE, codeOf(() -> service.setUserRole(roleChange(ADMIN_ID, "user"))));
		assertEquals(BaseError.UNKNOWN_ROLE, codeOf(() -> service.setUserRole(roleChange(OTHER_ID, "ghost"))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.setUserRole(roleChange("not-an-id", "user"))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.setUserRole(null)));

		when(users.findById(any())).thenReturn(null);
		assertEquals(BaseError.USER_NOT_FOUND, codeOf(() -> service.setUserRole(roleChange(OTHER_ID, "user"))));

		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "admin"));
		when(roles.countUsersByRole(any())).thenReturn(1L);
		assertEquals(BaseError.LAST_ADMIN, codeOf(() -> service.setUserRole(roleChange(OTHER_ID, "user"))));
		verify(users, never()).updateRole(any());

		when(roles.countUsersByRole(any())).thenReturn(2L);
		when(users.updateRole(any())).thenReturn(user(OTHER_ID, "b@example.com", "user"));
		service.setUserRole(roleChange(OTHER_ID, "user"));
		verify(users).updateRole(any());
	}

	private com.wealth.common.model.dto.admin.UserActiveRequestDto activeChange(String userId, Boolean active) {
		com.wealth.common.model.dto.admin.UserActiveRequestDto r = new com.wealth.common.model.dto.admin.UserActiveRequestDto();
		r.setUserId(userId);
		r.setActive(active);
		return r;
	}

	private com.wealth.common.model.dto.admin.UserRemoveRequestDto removal(String userId, String email) {
		com.wealth.common.model.dto.admin.UserRemoveRequestDto r = new com.wealth.common.model.dto.admin.UserRemoveRequestDto();
		r.setUserId(userId);
		r.setEmail(email);
		return r;
	}

	private com.wealth.bss.common.model.entity.WealthUserEntity user(String id, String email, String role, boolean active) {
		com.wealth.bss.common.model.entity.WealthUserEntity u = user(id, email, role);
		u.setActive(active);
		return u;
	}

	@Test
	void theUsersListSaysWhoIsDeactivatedAndAUserReadWithoutTheFlagCountsAsActive() {
		when(users.findAll()).thenReturn(List.of(user(ADMIN_ID, "a@example.com", "admin"), user(OTHER_ID, "b@example.com", "user", false)));
		assertEquals(List.of(true, false), service.listUsers().stream().map(u -> u.isActive()).toList());
	}

	@Test
	void anAdminDeactivatesAUserWhoIsThenSignedOutAndActivatesThemAgain() {
		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", true));
		when(users.updateActive(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", false));

		assertEquals(false, service.setUserActive(activeChange(OTHER_ID, false)).isActive());

		ArgumentCaptor<com.wealth.bss.common.model.entity.WealthUserEntity> change = ArgumentCaptor.forClass(com.wealth.bss.common.model.entity.WealthUserEntity.class);
		verify(users).updateActive(change.capture());
		assertEquals(OTHER_ID, change.getValue().getId());
		assertEquals(Boolean.FALSE, change.getValue().getActive());
		verify(context).evict(OTHER_ID);

		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", false));
		when(users.updateActive(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", true));
		assertEquals(true, service.setUserActive(activeChange(OTHER_ID, true)).isActive());
	}

	@Test
	void aUserAlreadyInTheAskedStateIsLeftAloneSoTheyAreNotSignedOut() {
		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", true));
		assertEquals(true, service.setUserActive(activeChange(OTHER_ID, true)).isActive());
		verify(users, never()).updateActive(any());
		verify(context, never()).evict(any());
	}

	@Test
	void deactivateAndRemoveAreForTheAdminAloneEvenForARoleThatHoldsTheUsersScreen() {
		doThrow(new KarthiException(BaseError.ADMIN_ONLY_ACTION)).when(context).requireAdmin();
		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", true));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.setUserActive(activeChange(OTHER_ID, false))));
		assertEquals(BaseError.ADMIN_ONLY_ACTION, codeOf(() -> service.removeUser(removal(OTHER_ID, "b@example.com"))));
		verify(users, never()).updateActive(any());
		verify(removals, never()).remove(any());
	}

	@Test
	void deactivateAndRemoveAreRefusedForYourOwnAccountBadIdsUnknownUsersAndAMissingChoice() {
		assertEquals(BaseError.OWN_ACCOUNT, codeOf(() -> service.setUserActive(activeChange(ADMIN_ID, false))));
		assertEquals(BaseError.OWN_ACCOUNT, codeOf(() -> service.removeUser(removal(ADMIN_ID.toUpperCase(), "a@example.com"))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.setUserActive(activeChange("not-an-id", false))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.removeUser(removal(null, "b@example.com"))));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.setUserActive(null)));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.removeUser(null)));

		when(users.findById(any())).thenReturn(null);
		assertEquals(BaseError.USER_NOT_FOUND, codeOf(() -> service.setUserActive(activeChange(OTHER_ID, false))));
		assertEquals(BaseError.USER_NOT_FOUND, codeOf(() -> service.removeUser(removal(OTHER_ID, "b@example.com"))));

		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", true));
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.setUserActive(activeChange(OTHER_ID, null))));
		verify(users, never()).updateActive(any());
		verify(removals, never()).remove(any());
	}

	@Test
	void removingNeedsThatUsersEmailTypedAndReportsWhatWasDeleted() {
		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", true));
		assertEquals(BaseError.USER_REMOVE_EMAIL_MISMATCH, codeOf(() -> service.removeUser(removal(OTHER_ID, "a@example.com"))));
		assertEquals(BaseError.USER_REMOVE_EMAIL_MISMATCH, codeOf(() -> service.removeUser(removal(OTHER_ID, null))));
		verify(removals, never()).remove(any());

		com.wealth.bss.common.model.entity.WealthRemovedUserEntity done = new com.wealth.bss.common.model.entity.WealthRemovedUserEntity();
		done.setEmail("b@example.com");
		done.setTableCount(7);
		done.setRowCount(412L);
		when(removals.remove(any())).thenReturn(done);

		com.wealth.common.model.dto.admin.UserRemovedDto result = service.removeUser(removal(OTHER_ID, " B@Example.com "));

		assertEquals("b@example.com", result.getEmail());
		assertEquals(7, result.getTables());
		assertEquals(412L, result.getRows());
		ArgumentCaptor<com.wealth.bss.common.model.entity.WealthRemovedUserEntity> asked = ArgumentCaptor.forClass(com.wealth.bss.common.model.entity.WealthRemovedUserEntity.class);
		verify(removals).remove(asked.capture());
		assertEquals(OTHER_ID, asked.getValue().getRemovedUser());
		assertEquals(ADMIN_ID, asked.getValue().getRemovedBy());
		assertEquals(Boolean.FALSE, asked.getValue().getForGood(), "a copy is kept unless the admin ticks for good");
		verify(context).evict(OTHER_ID);
	}

	@Test
	void aRemovalForGoodAsksForNoCopyAndStillReportsTheEmailThoughNoneIsStored() {
		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", true));
		com.wealth.bss.common.model.entity.WealthRemovedUserEntity done = new com.wealth.bss.common.model.entity.WealthRemovedUserEntity();
		done.setTableCount(3);
		done.setRowCount(20L);
		when(removals.remove(any())).thenReturn(done);
		com.wealth.common.model.dto.admin.UserRemoveRequestDto request = removal(OTHER_ID, "b@example.com");
		request.setForGood(Boolean.TRUE);

		com.wealth.common.model.dto.admin.UserRemovedDto result = service.removeUser(request);

		assertEquals("b@example.com", result.getEmail(), "from the user as looked up: the saved record has no email");
		assertEquals(20L, result.getRows());
		ArgumentCaptor<com.wealth.bss.common.model.entity.WealthRemovedUserEntity> asked = ArgumentCaptor.forClass(com.wealth.bss.common.model.entity.WealthRemovedUserEntity.class);
		verify(removals).remove(asked.capture());
		assertEquals(Boolean.TRUE, asked.getValue().getForGood());
	}

	@Test
	void aRemovalThatFailsInTheDatabaseIsReportedAsNothingDeletedAndAUserGoneMeanwhileAsNotFound() {
		when(users.findById(any())).thenReturn(user(OTHER_ID, "b@example.com", "user", true));
		when(removals.remove(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("blocked"));
		assertEquals(BaseError.USER_REMOVE_FAILED, codeOf(() -> service.removeUser(removal(OTHER_ID, "b@example.com"))));
		verify(context, never()).evict(any());

		org.mockito.Mockito.reset(removals);
		when(removals.remove(any())).thenReturn(null);
		assertEquals(BaseError.USER_NOT_FOUND, codeOf(() -> service.removeUser(removal(OTHER_ID, "b@example.com"))));
	}

	@Test
	void recordsAreTheCallersOwnWithTheSearchAndTheCreatedTime() {
		WealthSnapshotEntity row = new WealthSnapshotEntity();
		row.setId("s1");
		row.setSourceName("Slice statement");
		row.setCrtdDt(new Timestamp(5000));
		when(snapshots.findByUser(any())).thenReturn(List.of(row));
		RecordsRequestDto request = new RecordsRequestDto();
		request.setQ("slice");

		List<SnapshotDto> result = service.listRecords(request);

		ArgumentCaptor<PaginationDto> page = ArgumentCaptor.forClass(PaginationDto.class);
		verify(snapshots).findByUser(page.capture());
		assertEquals(ADMIN_ID, page.getValue().getUserId());
		assertEquals("slice", page.getValue().getSearchText());
		assertEquals("Slice statement", result.get(0).getSourceName());
		assertEquals(new Timestamp(5000), result.get(0).getCreatedAt());
	}

	@Test
	void listRecordsWithAnIdReturnsOnlyThatRecordWithItsData() {
		WealthSnapshotEntity row = new WealthSnapshotEntity();
		row.setId("s1");
		row.setPayload("{\"a\":1}");
		row.setCrtdDt(new Timestamp(5000));
		when(snapshots.findOne(ADMIN_ID, "s1")).thenReturn(row);
		RecordsRequestDto request = new RecordsRequestDto();
		request.setId("s1");

		List<SnapshotDto> result = service.listRecords(request);

		assertEquals(1, result.size());
		assertEquals("{\"a\":1}", result.get(0).getPayload());
		verify(snapshots, never()).findByUser(any());
	}

	@Test
	void listRecordsWithAnIdThatIsNotTheCallersIsRefused() {
		RecordsRequestDto request = new RecordsRequestDto();
		request.setId("other");
		assertEquals(BaseError.INVALID_REQUEST, codeOf(() -> service.listRecords(request)));
	}
}

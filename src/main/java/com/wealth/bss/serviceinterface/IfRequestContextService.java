package com.wealth.bss.serviceinterface;

import com.wealth.common.client.NexusServiceClient;

public interface IfRequestContextService extends NexusServiceClient {

	// Call after a role change, logout or password reset so the next request reloads from the database.
	void evict(String userId);

	// Throws ADMIN_ONLY_ACTION unless the caller of this request is an admin. Used by every admin-only action.
	void requireAdmin();

	// Throws ADMIN_ONLY_ACTION unless the caller is an admin or the caller's role has this menu (a row of wealth_menus). Used by the screens that used to be admin only: a role can be given them in Menus by role.
	// A role with nothing saved has none of them.
	void requireMenu(String menuKey);

	// Whether the role is admin or has this menu ticked.
	boolean roleHasMenu(String role, String menuKey);
}

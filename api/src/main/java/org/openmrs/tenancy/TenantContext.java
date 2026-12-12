/**
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.tenancy;

/**
 * Holds the tenant of the current thread. Threads without a tenant (startup, scheduler, daemons)
 * run as {@link #SYSTEM}, the root tenant that is not filtered.
 */
public final class TenantContext {

	public static final String SYSTEM = "system";

	/**
	 * Filter condition for shared plus own rows: a tenant sees the root tenant's rows and its own, the
	 * root tenant sees every row
	 */
	public static final String SHARED_OR_OWN = "(:tenantId = 'system' OR tenant_id = :tenantId OR tenant_id = 'system')";

	private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

	private TenantContext() {
	}

	public static String get() {
		String tenant = CURRENT.get();
		return tenant == null ? SYSTEM : tenant;
	}

	public static void set(String tenant) {
		CURRENT.set(tenant);
	}

	public static void clear() {
		CURRENT.remove();
	}
}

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

import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The tenants known to this server, read from the {@code tenant} table.
 */
@Component
public class TenantRegistry {

	private final SessionFactory sessionFactory;

	@Autowired
	public TenantRegistry(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	/**
	 * Runs on every request, before the request's tenant and Hibernate session exist: it reads by
	 * primary key in a stateless session, which uses neither the session cache nor the second-level
	 * cache, so a tenant disabled in the database is refused on its next request.
	 *
	 * @param tenantId a tenant id taken from a host name
	 * @return true if the tenant exists and is enabled
	 */
	public boolean isActive(String tenantId) {
		try (StatelessSession session = sessionFactory.openStatelessSession()) {
			Tenant tenant = session.get(Tenant.class, tenantId);
			return tenant != null && tenant.isEnabled();
		}
	}
}

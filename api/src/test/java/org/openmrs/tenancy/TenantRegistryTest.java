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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TenantRegistryTest extends BaseContextSensitiveNonTransactionalTest {

	@AfterEach
	public void cleanUp() {
		deleteAllData();
	}

	@Test
	public void isActive_shouldBeTrueOnlyForAKnownEnabledTenant() {
		save(new Tenant("a", "Clinic A"));
		Tenant disabled = new Tenant("b", "Clinic B");
		disabled.setEnabled(false);
		save(disabled);
		TenantRegistry registry = applicationContext.getBean(TenantRegistry.class);

		assertTrue(registry.isActive("a"));
		assertFalse(registry.isActive("b"));
		assertFalse(registry.isActive("c"));
	}

	@Test
	public void isActive_shouldSeeATenantDisabledAfterItWasRead() {
		Tenant tenant = new Tenant("a", "Clinic A");
		save(tenant);
		TenantRegistry registry = applicationContext.getBean(TenantRegistry.class);
		assertTrue(registry.isActive("a"));

		tenant.setEnabled(false);
		save(tenant);

		assertFalse(registry.isActive("a"));
	}

	private void save(Tenant tenant) {
		new TransactionTemplate(applicationContext.getBean(PlatformTransactionManager.class)).executeWithoutResult(
		    status -> applicationContext.getBean(SessionFactory.class).getCurrentSession().merge(tenant));
	}
}

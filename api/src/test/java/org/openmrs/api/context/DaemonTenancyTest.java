/**
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.api.context;

import java.util.List;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.tenancy.TenantContext;
import org.openmrs.test.jupiter.BaseContextSensitiveTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A daemon thread runs in the tenant of the thread that started it, and a pooled thread keeps no
 * tenant from its previous task.
 */
public class DaemonTenancyTest extends BaseContextSensitiveTest {

	@AfterEach
	public void clearTenant() {
		TenantContext.clear();
	}

	@Test
	public void runNewDaemonTask_shouldRunInTheTenantOfTheThreadThatStartedIt() throws Exception {
		TenantContext.set("c");
		assertEquals(List.of("c", "c"), tenantsSeenByDaemonThread());

		TenantContext.clear();
		for (int i = 0; i < 5; i++) {
			assertEquals(List.of(TenantContext.SYSTEM, TenantContext.SYSTEM), tenantsSeenByDaemonThread());
		}
	}

	/** @return the TenantContext and the session's tenant that a new daemon task sees */
	private List<String> tenantsSeenByDaemonThread() throws Exception {
		SessionFactory sessionFactory = applicationContext.getBean(SessionFactory.class);
		PlatformTransactionManager transactionManager = applicationContext.getBean(PlatformTransactionManager.class);
		return Daemon
		        .runNewDaemonTask(
		            () -> new TransactionTemplate(transactionManager).execute(status -> List.of(TenantContext.get(),
		                String.valueOf(sessionFactory.getCurrentSession().getTenantIdentifierValue()))),
		            Daemon.callerKey())
		        .get();
	}
}

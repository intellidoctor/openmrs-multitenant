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

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.User;
import org.openmrs.api.context.Context;
import org.openmrs.api.context.UsernamePasswordCredentials;
import org.openmrs.scheduler.SchedulerService;
import org.openmrs.scheduler.TaskContext;
import org.openmrs.scheduler.TaskData;
import org.openmrs.scheduler.TaskHandler;
import org.openmrs.tenancy.TenantProvisioning.NewUser;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A scheduled job must run in the tenant that queued it: a job a tenant user queues must neither
 * see other tenants' rows nor write rows outside its tenant.
 */
public class ScheduledTaskTenancyTest extends BaseContextSensitiveNonTransactionalTest {

	/**
	 * What each probe job saw, by its key: TenantContext, session tenant, other tenant's user found.
	 */
	static final Map<String, List<String>> SEEN = new ConcurrentHashMap<>();

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
		Context.logout();
		deleteAllData();
	}

	@Test
	public void schedule_shouldRunAJobQueuedInATenantInThatTenant() throws InterruptedException {
		TenantProvisioning provisioning = applicationContext.getBean(TenantProvisioning.class);
		provisioning.createTenant("c", "Clinic C");
		provisioning.createTenant("d", "Clinic D");
		provisioning.createUser("c", maria("Mariapass1C"));
		String mariaInD = provisioning.createUser("d", maria("Mariapass1D"));

		TenantContext.set("c");
		Context.logout();
		Context.authenticate(new UsernamePasswordCredentials("maria", "Mariapass1C"));
		String key = queueProbe(mariaInD);

		assertEquals(List.of("c", "c", "false"), awaitProbe(key));
	}

	@Test
	public void schedule_shouldRunAJobQueuedByRootAsRoot() throws InterruptedException {
		String key = queueProbe(UUID.randomUUID().toString());

		assertEquals(List.of(TenantContext.SYSTEM, TenantContext.SYSTEM, "false"), awaitProbe(key));
	}

	private String queueProbe(String otherUserUuid) {
		TenantProbe probe = new TenantProbe();
		probe.setKey(UUID.randomUUID().toString());
		probe.setOtherUserUuid(otherUserUuid);
		assertNotNull(Context.getRegisteredComponent("schedulerService", SchedulerService.class).schedule(probe));
		return probe.getKey();
	}

	private static List<String> awaitProbe(String key) throws InterruptedException {
		long deadline = System.currentTimeMillis() + 60000;
		while (!SEEN.containsKey(key) && System.currentTimeMillis() < deadline) {
			Thread.sleep(200);
		}
		return SEEN.get(key);
	}

	private static NewUser maria(String password) {
		return new NewUser("maria", password, "Maria", "Souza", "F", List.of("Provider"));
	}

	public static class TenantProbe implements TaskData {

		private static final long serialVersionUID = 1L;

		private String key;

		private String otherUserUuid;

		public String getKey() {
			return key;
		}

		public void setKey(String key) {
			this.key = key;
		}

		public String getOtherUserUuid() {
			return otherUserUuid;
		}

		public void setOtherUserUuid(String otherUserUuid) {
			this.otherUserUuid = otherUserUuid;
		}
	}

	@Component
	public static class TenantProbeHandler implements TaskHandler<TenantProbe> {

		private final SessionFactory sessionFactory;

		private final PlatformTransactionManager transactionManager;

		public TenantProbeHandler(SessionFactory sessionFactory, PlatformTransactionManager transactionManager) {
			this.sessionFactory = sessionFactory;
			this.transactionManager = transactionManager;
		}

		@Override
		public void execute(TenantProbe probe, TaskContext taskContext) {
			List<String> seen = new TransactionTemplate(transactionManager).execute(status -> List.of(TenantContext.get(),
			    String.valueOf(sessionFactory.getCurrentSession().getTenantIdentifierValue()),
			    String.valueOf(!sessionFactory.getCurrentSession().createQuery("from User where uuid = :uuid", User.class)
			            .setParameter("uuid", probe.getOtherUserUuid()).list().isEmpty())));
			SEEN.put(probe.getKey(), seen);
		}
	}
}

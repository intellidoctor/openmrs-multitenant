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
import java.util.function.Supplier;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Role;
import org.openmrs.User;
import org.openmrs.api.APIException;
import org.openmrs.api.context.Context;
import org.openmrs.api.db.ContextDAO;
import org.openmrs.tenancy.TenantProvisioning.NewUser;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;
import org.openmrs.util.RoleConstants;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TenantProvisioningTest extends BaseContextSensitiveNonTransactionalTest {

	private TenantProvisioning provisioning;

	@BeforeEach
	public void setUp() {
		provisioning = applicationContext.getBean(TenantProvisioning.class);
	}

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
		deleteAllData();
	}

	@Test
	public void createTenant_shouldRegisterAValidTenantOnce() {
		provisioning.createTenant("clinic-c", "Clinic C");

		assertTrue(applicationContext.getBean(TenantRegistry.class).isActive("clinic-c"));
		assertEquals(List.of("clinic-c"), provisioning.getTenants().stream().map(Tenant::getId).toList());
		assertThrows(IllegalStateException.class, () -> provisioning.createTenant("clinic-c", "Again"));
		for (String invalid : new String[] { "system", "1c", "Clinic", "c_d", "", null }) {
			assertThrows(IllegalArgumentException.class, () -> provisioning.createTenant(invalid, "Name"));
		}
	}

	@Test
	public void provisioning_shouldRefuseCallsFromATenant() {
		provisioning.createTenant("c", "Clinic C");
		TenantContext.set("c");

		assertThrows(IllegalStateException.class, () -> provisioning.createTenant("d", "Clinic D"));
		assertThrows(IllegalStateException.class, () -> provisioning.createUser("c", maria("Mariapass1")));
		assertThrows(IllegalStateException.class, () -> provisioning.getTenants());
	}

	@Test
	public void createUser_shouldCreateTheUserInsideItsTenant() {
		provisioning.createTenant("c", "Clinic C");
		provisioning.createTenant("d", "Clinic D");

		String inC = provisioning.createUser("c", maria("Mariapass1C"));
		String inD = provisioning.createUser("d", maria("Mariapass1D"));

		User user = inTenant("c", () -> Context.getUserService().getUserByUuid(inC));
		assertNotNull(user);
		assertEquals("c", user.getTenantId());
		assertTrue(inTenant("c", () -> Context.getUserService().getUserByUuid(inC).hasRole("Provider")));
		assertEquals(null, inTenant("c", () -> Context.getUserService().getUserByUuid(inD)));
		ContextDAO contextDAO = applicationContext.getBean(ContextDAO.class);
		assertEquals(inD, inTenant("d", () -> contextDAO.authenticate("maria", "Mariapass1D").getUuid()));
	}

	@Test
	public void createUser_shouldRefuseUnknownTenantsAndRolesAndSuperuser() {
		provisioning.createTenant("c", "Clinic C");
		Role boss = new Role("Clinic Boss", "inherits superuser");
		boss.setInheritedRoles(java.util.Set.of(Context.getUserService().getRole(RoleConstants.SUPERUSER)));
		inTenant(TenantContext.SYSTEM, () -> Context.getUserService().saveRole(boss));

		assertThrows(IllegalArgumentException.class, () -> provisioning.createUser("zz", maria("Mariapass1")));
		assertThrows(IllegalArgumentException.class, () -> provisioning.createUser("c", withRole("No Such Role")));
		assertThrows(IllegalArgumentException.class, () -> provisioning.createUser("c", withRole(RoleConstants.SUPERUSER)));
		assertThrows(IllegalArgumentException.class, () -> provisioning.createUser("c", withRole("Clinic Boss")));
		assertEquals(0, inTenant("c", () -> Context.getUserService().getUsersByName("Maria", "Souza", true).size()));
	}

	@Test
	public void createUser_shouldLeaveNoPersonBehindWhenTheUserIsRefused() {
		provisioning.createTenant("c", "Clinic C");
		provisioning.createUser("c", maria("Mariapass1"));

		assertThrows(APIException.class, () -> provisioning.createUser("c", maria("Mariapass2")));
		assertThrows(APIException.class,
		    () -> provisioning.createUser("c", new NewUser("maria2", "weak", "Maria", "Souza", "F", List.of())));

		assertEquals(1L, inTenant("c", () -> applicationContext.getBean(SessionFactory.class).getCurrentSession()
		        .createQuery("select count(n) from PersonName n where n.familyName = 'Souza'", Long.class).uniqueResult()));
	}

	private static NewUser maria(String password) {
		return new NewUser("maria", password, "Maria", "Souza", "F", List.of("Provider"));
	}

	private static NewUser withRole(String role) {
		return new NewUser("maria", "Mariapass1", "Maria", "Souza", "F", List.of(role));
	}

	private <T> T inTenant(String tenant, Supplier<T> work) {
		TenantContext.set(tenant);
		try {
			// Each request has its own session; the test shares one, so start clean as a new request would
			return new TransactionTemplate(applicationContext.getBean(PlatformTransactionManager.class)).execute(status -> {
				Context.clearSession();
				return work.get();
			});
		} finally {
			TenantContext.clear();
		}
	}
}

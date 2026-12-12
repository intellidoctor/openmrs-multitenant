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

import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Location;
import org.openmrs.LocationTag;
import org.openmrs.User;
import org.openmrs.api.context.Context;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SharedRowWriteGuardTest extends BaseContextSensitiveNonTransactionalTest {

	private static final int ADMIN_USER_ID = 1;

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
		deleteAllData();
	}

	@Test
	public void saveLocation_shouldNotLetATenantRenameOrPurgeASharedLocation() {
		String name = inTenant(TenantContext.SYSTEM, () -> sharedLocation().getName());

		assertThrows(AccessDeniedException.class, () -> inTenant("a", () -> {
			Location shared = sharedLocation();
			shared.setName("Renamed by a");
			return Context.getLocationService().saveLocation(shared);
		}));
		assertThrows(AccessDeniedException.class, () -> inTenant("a", () -> {
			Context.getLocationService().purgeLocation(sharedLocation());
			return null;
		}));

		assertEquals(name, inTenant(TenantContext.SYSTEM, () -> sharedLocation().getName()));
	}

	@Test
	public void saveLocation_shouldNotLetATenantTagASharedLocation() {
		LocationTag tag = inTenant(TenantContext.SYSTEM,
		    () -> Context.getLocationService().saveLocationTag(new LocationTag("Shared tag", null)));

		// only the collection changes, so the flush fires no update of the location itself
		AccessDeniedException denied = assertThrows(AccessDeniedException.class, () -> inTenant("a", () -> {
			sharedLocation().addTag(Context.getLocationService().getLocationTagByUuid(tag.getUuid()));
			Context.flushSession();
			return null;
		}));
		assertTrue(denied.getMessage().startsWith(Location.class.getName() + " 1 "), denied.getMessage());

		assertFalse(inTenant(TenantContext.SYSTEM,
		    () -> sharedLocation().getTags().stream().anyMatch(t -> tag.getUuid().equals(t.getUuid()))));
	}

	@Test
	public void saveUser_shouldNotLetATenantGiveASystemUserARole() {
		// admin doesn't hold Provider in the test data; the user row is blocked as well as its roles
		AccessDeniedException denied = assertThrows(AccessDeniedException.class, () -> inTenant("a", () -> {
			Context.getUserService().getUser(ADMIN_USER_ID).addRole(Context.getUserService().getRole("Provider"));
			Context.flushSession();
			return null;
		}));
		assertTrue(denied.getMessage().startsWith(User.class.getName() + " 1 "), denied.getMessage());
		assertFalse(
		    inTenant(TenantContext.SYSTEM, () -> Context.getUserService().getUser(ADMIN_USER_ID).hasRole("Provider", true)));
	}

	@Test
	public void saveLocation_shouldLetATenantChangeItsOwnLocationAndRootChangeASharedOne() {
		Integer clinicId = inTenant("a", () -> {
			Location clinic = new Location();
			clinic.setName("Clinic A");
			clinic.setParentLocation(sharedLocation());
			return Context.getLocationService().saveLocation(clinic).getLocationId();
		});
		inTenant("a", () -> {
			Location clinic = Context.getLocationService().getLocation(clinicId);
			clinic.setName("Clinic A renamed");
			return Context.getLocationService().saveLocation(clinic);
		});
		inTenant(TenantContext.SYSTEM, () -> {
			Location shared = sharedLocation();
			shared.setName("Renamed by root");
			return Context.getLocationService().saveLocation(shared);
		});

		assertEquals("Clinic A renamed", inTenant("a", () -> Context.getLocationService().getLocation(clinicId).getName()));
		assertEquals("Renamed by root", inTenant("a", () -> sharedLocation().getName()));
		assertNotNull(inTenant("a", () -> Context.getLocationService().getLocation(clinicId).getParentLocation()));
	}

	private static Location sharedLocation() {
		return Context.getLocationService().getLocation(Location.LOCATION_UNKNOWN);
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

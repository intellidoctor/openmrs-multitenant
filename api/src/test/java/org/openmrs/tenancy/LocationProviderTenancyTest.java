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

import java.util.Date;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Location;
import org.openmrs.Person;
import org.openmrs.PersonName;
import org.openmrs.Provider;
import org.openmrs.api.context.Context;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locations and providers are shared plus own: a tenant sees the root tenant's rows and its own,
 * never another tenant's.
 */
public class LocationProviderTenancyTest extends BaseContextSensitiveNonTransactionalTest {

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
		deleteAllData();
	}

	@Test
	public void getLocation_shouldShowSharedLocationsToEveryTenantAndOwnLocationsOnlyToTheirTenant() {
		Location clinic = inTenant("a", () -> {
			Location location = new Location();
			location.setName("Clinic A");
			location.setParentLocation(Context.getLocationService().getLocation(Location.LOCATION_UNKNOWN));
			return Context.getLocationService().saveLocation(location);
		});
		Integer id = clinic.getLocationId();
		String uuid = clinic.getUuid();

		assertNotNull(inTenant("a", () -> Context.getLocationService().getLocation(id)));
		assertNotNull(inTenant("b", () -> Context.getLocationService().getLocation(Location.LOCATION_UNKNOWN)));
		assertNull(inTenant("b", () -> Context.getLocationService().getLocation(id)));
		assertNull(inTenant("b", () -> Context.getLocationService().getLocationByUuid(uuid)));
		assertFalse(inTenant("b",
		    () -> Context.getLocationService().getAllLocations().stream().anyMatch(l -> uuid.equals(l.getUuid()))));
		assertFalse(inTenant("b", () -> Context.getLocationService().getLocation(Location.LOCATION_UNKNOWN)
		        .getChildLocations().stream().anyMatch(l -> uuid.equals(l.getUuid()))));
		assertTrue(inTenant("a", () -> Context.getLocationService().getLocation(Location.LOCATION_UNKNOWN)
		        .getChildLocations().stream().anyMatch(l -> uuid.equals(l.getUuid()))));
		assertNotNull(Context.getLocationService().getLocationByUuid(uuid));
	}

	@Test
	public void getProvider_shouldShowAProviderOnlyToTheTenantOfItsPerson() {
		Provider saved = inTenant("a", () -> {
			Person person = new Person();
			person.addName(new PersonName("Maria", null, "Souza"));
			person.setGender("F");
			person.setBirthdate(new Date(0));
			Provider provider = new Provider();
			provider.setPerson(Context.getPersonService().savePerson(person));
			provider.setIdentifier("PROV-A");
			return Context.getProviderService().saveProvider(provider);
		});
		Integer id = saved.getProviderId();
		String uuid = saved.getUuid();

		assertEquals("PROV-A", inTenant("a", () -> Context.getProviderService().getProvider(id).getIdentifier()));
		assertNull(inTenant("b", () -> Context.getProviderService().getProvider(id)));
		assertNull(inTenant("b", () -> Context.getProviderService().getProviderByUuid(uuid)));
		assertFalse(inTenant("b",
		    () -> Context.getProviderService().getAllProviders().stream().anyMatch(p -> uuid.equals(p.getUuid()))));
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

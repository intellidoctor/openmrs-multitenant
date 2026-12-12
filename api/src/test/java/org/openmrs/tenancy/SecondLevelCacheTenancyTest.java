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
import java.util.function.Function;

import org.hibernate.CacheMode;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Location;
import org.openmrs.Person;
import org.openmrs.PersonAddress;
import org.openmrs.PersonName;
import org.openmrs.api.context.Context;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The second-level cache is shared by every tenant. A row one tenant loaded into it must still be
 * hidden from other tenants that load it by id. Each test first checks that the row is served from
 * the cache, so it covers the cached path and not only the database one.
 */
public class SecondLevelCacheTenancyTest extends BaseContextSensitiveNonTransactionalTest {

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
		deleteAllData();
	}

	@Test
	public void find_shouldNotServeAnotherTenantsCachedLocation() {
		Integer id = inSession("a", session -> {
			Location location = new Location();
			location.setName("Cached Clinic A");
			session.persist(location);
			return location.getLocationId();
		});
		assertServedFromCache("a", Location.class, id);

		assertNull(inSession("b", session -> session.find(Location.class, id)));
	}

	@Test
	public void find_shouldNotServeAnotherTenantsCachedPersonOrName() {
		Person saved = inSession("a", this::savePersonWithAddress);
		Integer personId = saved.getPersonId();
		Integer nameId = saved.getPersonName().getPersonNameId();
		assertServedFromCache("a", Person.class, personId);
		assertServedFromCache("a", PersonName.class, nameId);

		assertNull(inSession("b", session -> session.find(Person.class, personId)));
		assertNull(inSession("b", session -> session.find(PersonName.class, nameId)));
	}

	@Test
	public void find_shouldNotServeAnotherTenantsCachedAddress() {
		Integer addressId = inSession("a", this::savePersonWithAddress).getPersonAddress().getPersonAddressId();
		assertServedFromCache("a", PersonAddress.class, addressId);

		assertNull(inSession("b", session -> session.find(PersonAddress.class, addressId)));
	}

	@Test
	public void evictEntity_shouldEvictTheCopyATenantCached() {
		Integer id = inSession("a", session -> {
			Location location = new Location();
			location.setName("Evicted Clinic A");
			session.persist(location);
			return location.getLocationId();
		});
		assertServedFromCache("a", Location.class, id);

		Context.evictEntity(inSession("a", session -> session.find(Location.class, id)));

		long hits = cacheHits(Location.class);
		assertNotNull(inSession("a", session -> session.find(Location.class, id)));
		assertEquals(hits, cacheHits(Location.class), "the evicted Location was served from the cache");
	}

	private Person savePersonWithAddress(Session session) {
		Person person = new Person();
		person.addName(new PersonName("Ana", null, "Lima"));
		person.setGender("F");
		person.setBirthdate(new Date(0));
		PersonAddress address = new PersonAddress();
		address.setAddress1("Rua A, 1");
		person.addAddress(address);
		session.persist(person);
		return person;
	}

	/**
	 * Loads the row twice as the tenant and checks that the second load is a cache hit, so the row is
	 * in the shared cache before another tenant asks for it.
	 */
	private void assertServedFromCache(String tenant, Class<?> type, Integer id) {
		assertNotNull(inSession(tenant, session -> session.find(type, id)));
		long hits = cacheHits(type);
		assertNotNull(inSession(tenant, session -> session.find(type, id)));
		assertEquals(hits + 1, cacheHits(type), type.getSimpleName() + " was not served from the second-level cache");
	}

	private long cacheHits(Class<?> type) {
		return sessionFactory().getStatistics().getEntityStatistics(type.getName()).getCacheHitCount();
	}

	private SessionFactory sessionFactory() {
		return applicationContext.getBean("sessionFactory", SessionFactory.class);
	}

	/**
	 * Runs the work as one request of the tenant would: in its own session, opened for that tenant and
	 * using the second-level cache. The test context's shared session can't stand in for this, because
	 * its tenant is fixed when it opens and it ignores the cache.
	 */
	private <T> T inSession(String tenant, Function<Session, T> work) {
		TenantContext.set(tenant);
		try (Session session = sessionFactory().withOptions().tenantIdentifier((Object) tenant).openSession()) {
			session.setCacheMode(CacheMode.NORMAL);
			Transaction transaction = session.beginTransaction();
			T result = work.apply(session);
			transaction.commit();
			return result;
		} finally {
			TenantContext.clear();
		}
	}
}

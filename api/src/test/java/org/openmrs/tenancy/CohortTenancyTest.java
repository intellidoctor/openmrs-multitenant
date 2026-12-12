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

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Cohort;
import org.openmrs.CohortMembership;
import org.openmrs.api.context.Context;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A cohort is a list of patients, so it belongs to the tenant that made it, members included.
 */
public class CohortTenancyTest extends BaseContextSensitiveNonTransactionalTest {

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
		deleteAllData();
	}

	@Test
	public void cohort_shouldBeSeenWithItsMembersOnlyByTheTenantThatMadeIt() {
		Cohort cohort = new Cohort("Cohort A", "patients of clinic a", new Integer[] { 2 });
		cohort.setCreator(Context.getAuthenticatedUser());
		cohort.setDateCreated(new Date());
		CohortMembership member = cohort.getMemberships().iterator().next();
		member.setCreator(Context.getAuthenticatedUser());
		member.setDateCreated(new Date());
		Integer id = inSession("a", session -> {
			session.persist(cohort);
			return cohort.getCohortId();
		});

		assertEquals(1, (int) inSession("a", session -> session.find(Cohort.class, id).getMemberships().size()));
		assertNull(inSession("b", session -> session.find(Cohort.class, id)));
		assertEquals(0, (int) inSession("b", session -> session.createQuery("from Cohort where uuid = :uuid", Cohort.class)
		        .setParameter("uuid", cohort.getUuid()).list().size()));
		assertEquals(0,
		    (int) inSession("b",
		        session -> session.createQuery("from CohortMembership where uuid = :uuid", CohortMembership.class)
		                .setParameter("uuid", member.getUuid()).list().size()));
		assertNotNull(inSession(TenantContext.SYSTEM, session -> session.find(Cohort.class, id)));
	}

	private SessionFactory sessionFactory() {
		return applicationContext.getBean("sessionFactory", SessionFactory.class);
	}

	/**
	 * Runs the work as one request of the tenant would: in its own session, opened for that tenant. The
	 * test context's shared session can't stand in for this, because its tenant is fixed when it opens.
	 */
	private <T> T inSession(String tenant, Function<Session, T> work) {
		TenantContext.set(tenant);
		try (Session session = sessionFactory().withOptions().tenantIdentifier((Object) tenant).openSession()) {
			Transaction transaction = session.beginTransaction();
			T result = work.apply(session);
			transaction.commit();
			return result;
		} finally {
			TenantContext.clear();
		}
	}
}

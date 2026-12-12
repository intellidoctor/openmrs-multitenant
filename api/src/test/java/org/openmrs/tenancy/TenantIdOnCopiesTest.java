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

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.openmrs.Allergy;
import org.openmrs.DrugOrder;
import org.openmrs.EncounterProvider;
import org.openmrs.Order;
import org.openmrs.PatientProgram;
import org.openmrs.PatientState;
import org.openmrs.PersonAttribute;
import org.openmrs.ReferralOrder;
import org.openmrs.Relationship;
import org.openmrs.TestOrder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A row made by copying another keeps the original's tenant. Without it, a copy saved from a root
 * session, such as a scheduler task or a patient merge, would be stamped "system".
 */
public class TenantIdOnCopiesTest {

	private static final String TENANT = "a";

	@Test
	public void cloneForDiscontinuing_shouldKeepTheTenantOfEveryOrderType() {
		assertEquals(TENANT, tenantOf(inTenant(new Order()).cloneForDiscontinuing()));
		assertEquals(TENANT, tenantOf(inTenant(new DrugOrder()).cloneForDiscontinuing()));
		assertEquals(TENANT, tenantOf(inTenant(new TestOrder()).cloneForDiscontinuing()));
		assertEquals(TENANT, tenantOf(inTenant(new ReferralOrder()).cloneForDiscontinuing()));
	}

	@Test
	public void copy_shouldKeepTheTenantOfAProgramAndItsStates() {
		PatientProgram program = inTenant(new PatientProgram());
		Set<PatientState> states = new HashSet<>();
		states.add(inTenant(new PatientState()));
		program.setStates(states);

		PatientProgram copy = program.copy();

		assertEquals(TENANT, tenantOf(copy));
		assertEquals(TENANT, tenantOf(copy.getStates().iterator().next()));
	}

	@Test
	public void copy_shouldKeepTheTenantOfPersonAttributeRelationshipAndEncounterProvider() {
		assertEquals(TENANT, tenantOf(inTenant(new PersonAttribute()).copy()));
		assertEquals(TENANT, tenantOf(inTenant(new Relationship()).copy()));
		assertEquals(TENANT, tenantOf(inTenant(new EncounterProvider()).copy()));
	}

	@Test
	public void copy_shouldGiveAnAllergyTheTenantOfTheAllergyItCopies() {
		Allergy copy = new Allergy();

		copy.copy(inTenant(new Allergy()));

		assertEquals(TENANT, tenantOf(copy));
	}

	private static <T> T inTenant(T row) {
		ReflectionTestUtils.setField(row, "tenantId", TENANT);
		return row;
	}

	private static Object tenantOf(Object row) {
		return ReflectionTestUtils.getField(row, "tenantId");
	}
}

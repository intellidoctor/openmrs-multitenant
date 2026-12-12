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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Patient;
import org.openmrs.PatientIdentifier;
import org.openmrs.PatientIdentifierType;
import org.openmrs.PatientIdentifierType.UniquenessBehavior;
import org.openmrs.PersonName;
import org.openmrs.api.APIException;
import org.openmrs.api.PatientService;
import org.openmrs.api.context.Context;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A globally unique identifier type (such as a CPF) must be unique within a tenant, not across
 * tenants: the same person can be a patient of two practices.
 */
public class IdentifierUniquenessPerTenantTest extends BaseContextSensitiveNonTransactionalTest {

	private static final int NATIONAL_ID_TYPE = 5;

	private static final String CPF = "52998224725";

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
		deleteAllData();
	}

	@Test
	public void savePatient_shouldAllowSameUniqueIdentifierInAnotherTenantButNotInTheSameTenant() {
		inTenant(TenantContext.SYSTEM, () -> {
			PatientService ps = Context.getPatientService();
			PatientIdentifierType type = ps.getPatientIdentifierType(NATIONAL_ID_TYPE);
			type.setUniquenessBehavior(UniquenessBehavior.UNIQUE);
			ps.savePatientIdentifierType(type);
		});

		inTenant("a", () -> Context.getPatientService().savePatient(newPatient("Ana")));

		assertThrows(APIException.class,
		    () -> inTenant("a", () -> Context.getPatientService().savePatient(newPatient("Alice"))),
		    "a duplicate in the same tenant must be rejected");

		assertDoesNotThrow(() -> inTenant("b", () -> Context.getPatientService().savePatient(newPatient("Bruno"))),
		    "the same identifier in another tenant must be accepted");
	}

	private void inTenant(String tenant, Runnable work) {
		TenantContext.set(tenant);
		try {
			new TransactionTemplate(applicationContext.getBean(PlatformTransactionManager.class))
			        .executeWithoutResult(status -> work.run());
		} finally {
			TenantContext.clear();
		}
	}

	private Patient newPatient(String givenName) {
		Patient patient = new Patient();
		patient.addName(new PersonName(givenName, null, "Silva"));
		patient.setGender("F");
		patient.setBirthdate(new Date(0));
		PatientIdentifier id = new PatientIdentifier(CPF,
		        Context.getPatientService().getPatientIdentifierType(NATIONAL_ID_TYPE),
		        Context.getLocationService().getLocation(1));
		id.setPreferred(true);
		patient.addIdentifier(id);
		return patient;
	}
}

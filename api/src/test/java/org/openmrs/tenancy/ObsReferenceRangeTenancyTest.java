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
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Obs;
import org.openmrs.ObsReferenceRange;
import org.openmrs.Patient;
import org.openmrs.PatientIdentifier;
import org.openmrs.PersonName;
import org.openmrs.api.context.Context;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * An obs's reference range is saved with the obs, and an obs without one still loads, inside a
 * tenant, where the tenant filters are active.
 */
public class ObsReferenceRangeTenancyTest extends BaseContextSensitiveNonTransactionalTest {

	private static final int WEIGHT_KG = 5089;

	private static final int TEXT_CONCEPT = 19;

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
		deleteAllData();
	}

	@Test
	public void saveObs_shouldSaveTheReferenceRangeOfANumericObsInATenant() {
		String uuid = inTenant("a", () -> {
			Obs obs = newObs(Context.getPatientService().savePatient(newPatient()), WEIGHT_KG);
			obs.setValueNumeric(70.0);
			return Context.getObsService().saveObs(obs, null).getUuid();
		});

		ObsReferenceRange range = inTenant("a", () -> Context.getObsService().getObsByUuid(uuid).getReferenceRange());

		assertNotNull(range);
		assertEquals(250.0, range.getHiNormal());
	}

	@Test
	public void getObsByUuid_shouldLoadAnObsWithoutReferenceRangeInATenant() {
		String uuid = inTenant("a", () -> {
			Obs obs = newObs(Context.getPatientService().savePatient(newPatient()), TEXT_CONCEPT);
			obs.setValueText("note");
			return Context.getObsService().saveObs(obs, null).getUuid();
		});

		AtomicReference<Obs> loaded = new AtomicReference<>();
		ObsReferenceRange range = inTenant("a", () -> {
			loaded.set(Context.getObsService().getObsByUuid(uuid));
			return loaded.get().getReferenceRange();
		});

		assertNotNull(loaded.get());
		assertNull(range);
		assertNull(inTenant("b", () -> Context.getObsService().getObsByUuid(uuid)));
	}

	private <T> T inTenant(String tenant, Supplier<T> work) {
		TenantContext.set(tenant);
		try {
			return new TransactionTemplate(applicationContext.getBean(PlatformTransactionManager.class))
			        .execute(status -> work.get());
		} finally {
			TenantContext.clear();
		}
	}

	private Patient newPatient() {
		Patient patient = new Patient();
		patient.addName(new PersonName("Ana", null, "Silva"));
		patient.setGender("F");
		patient.setBirthdate(new Date(0));
		PatientIdentifier id = new PatientIdentifier("REF-1", Context.getPatientService().getPatientIdentifierType(2),
		        Context.getLocationService().getLocation(1));
		id.setPreferred(true);
		patient.addIdentifier(id);
		return patient;
	}

	private Obs newObs(Patient patient, int conceptId) {
		Obs obs = new Obs();
		obs.setPerson(patient);
		obs.setConcept(Context.getConceptService().getConcept(conceptId));
		obs.setObsDatetime(new Date());
		return obs;
	}
}

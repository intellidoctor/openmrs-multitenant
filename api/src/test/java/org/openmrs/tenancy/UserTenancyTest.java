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
import org.openmrs.User;
import org.openmrs.api.context.Context;
import org.openmrs.api.context.ContextAuthenticationException;
import org.openmrs.api.context.UsernamePasswordCredentials;
import org.openmrs.api.db.ContextDAO;
import org.openmrs.api.db.DAOException;
import org.openmrs.test.jupiter.BaseContextSensitiveNonTransactionalTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class UserTenancyTest extends BaseContextSensitiveNonTransactionalTest {

	private static final int ADMIN_USER_ID = 1;

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
		deleteAllData();
	}

	@Test
	public void getUser_shouldLetATenantReadTheSystemUserThatCreatedSharedMetadata() {
		String creatorName = inTenant("a", () -> Context.getLocationService().getLocation(Location.LOCATION_UNKNOWN)
		        .getCreator().getPersonName().getFullName());
		assertNotNull(creatorName);
	}

	@Test
	public void getUser_shouldHideUsersOfOtherTenantsAndSystemPersonsWithoutAUser() {
		Integer systemPersonId = Context.getPersonService().savePerson(newPerson("Root", "Patient")).getPersonId();
		Integer userB = inTenant("b", () -> {
			User user = new User(Context.getPersonService().savePerson(newPerson("Bob", "Silva")));
			user.setUsername("bob-test");
			return Context.getUserService().createUser(user, "Bobpass123").getUserId();
		});

		assertNull(inTenant("a", () -> Context.getPersonService().getPerson(systemPersonId)));
		assertNull(inTenant("a", () -> Context.getUserService().getUser(userB)));
		assertEquals("b", inTenant("b", () -> Context.getUserService().getUser(userB).getTenantId()));
	}

	@Test
	public void authenticate_shouldNotLetASystemUserLogInOnATenant() {
		UsernamePasswordCredentials admin = (UsernamePasswordCredentials) getCredentials();
		ContextDAO contextDAO = applicationContext.getBean(ContextDAO.class);

		assertThrows(ContextAuthenticationException.class,
		    () -> inTenant("a", () -> contextDAO.authenticate(admin.getUsername(), admin.getPassword())));
		assertEquals(ADMIN_USER_ID, (int) inTenant(TenantContext.SYSTEM,
		    () -> contextDAO.authenticate(admin.getUsername(), admin.getPassword()).getUserId()));
	}

	@Test
	public void changePassword_shouldNotLetATenantChangeTheCredentialsOfASystemUser() {
		assertThrows(AccessDeniedException.class, () -> inTenant("a", () -> {
			Context.getUserService().changePassword(Context.getUserService().getUser(ADMIN_USER_ID), "Hijack123");
			return null;
		}));
		assertThrows(AccessDeniedException.class, () -> inTenant("a", () -> {
			Context.getUserService().changeQuestionAnswer(Context.getUserService().getUser(ADMIN_USER_ID), "q", "a");
			return null;
		}));
	}

	@Test
	public void createUser_shouldLetTwoTenantsEachHaveTheSameUsername() {
		Integer mariaA = inTenant("a", () -> newUser("maria", "Mariapass1A"));
		Integer mariaB = inTenant("b", () -> newUser("maria", "Mariapass1B"));
		ContextDAO contextDAO = applicationContext.getBean(ContextDAO.class);

		assertEquals(mariaA, inTenant("a", () -> contextDAO.authenticate("maria", "Mariapass1A").getUserId()));
		assertEquals(mariaB, inTenant("b", () -> contextDAO.authenticate("maria", "Mariapass1B").getUserId()));
		assertThrows(ContextAuthenticationException.class,
		    () -> inTenant("b", () -> contextDAO.authenticate("maria", "Mariapass1A")));
	}

	@Test
	public void createUser_shouldRefuseAUsernameAlreadyUsedInTheSameTenantOrBySystem() {
		inTenant("a", () -> newUser("maria", "Mariapass1A"));

		assertThrows(DAOException.class, () -> inTenant("a", () -> newUser("maria", "Otherpass1")));
		assertThrows(DAOException.class, () -> inTenant("a", () -> newUser("admin", "Otherpass1")));
	}

	private Integer newUser(String username, String password) {
		User user = new User(Context.getPersonService().savePerson(newPerson("Maria", "Souza")));
		user.setUsername(username);
		return Context.getUserService().createUser(user, password).getUserId();
	}

	private static Person newPerson(String given, String family) {
		Person person = new Person();
		person.addName(new PersonName(given, null, family));
		person.setGender("F");
		person.setBirthdate(new Date(0));
		return person;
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

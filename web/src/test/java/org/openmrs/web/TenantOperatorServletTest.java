/**
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.web;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openmrs.api.db.DAOException;
import org.openmrs.tenancy.Tenant;
import org.openmrs.tenancy.TenantContext;
import org.openmrs.tenancy.TenantProvisioning;
import org.openmrs.tenancy.TenantProvisioning.NewUser;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TenantOperatorServletTest {

	private static final String TOKEN = "0123456789abcdef0123456789abcdef";

	private final TenantProvisioning provisioning = mock(TenantProvisioning.class);

	@AfterEach
	public void cleanUp() {
		TenantContext.clear();
	}

	@Test
	public void shouldBeOffWithoutATokenOfAtLeast32Characters() throws Exception {
		for (String token : new String[] { null, "", "short-token" }) {
			TenantOperatorServlet servlet = new TenantOperatorServlet(() -> token, provisioning);
			assertEquals(404, call(servlet, "GET", "/tenants", null, "Bearer " + token).getStatus());
		}
		verify(provisioning, never()).getTenants();
	}

	@Test
	public void shouldRefuseAMissingOrWrongToken() throws Exception {
		for (String authorization : new String[] { null, TOKEN, "Bearer " + TOKEN + "x", "Basic " + TOKEN }) {
			MockHttpServletResponse response = call(servlet(), "GET", "/tenants", null, authorization);
			assertEquals(401, response.getStatus());
			assertEquals("Bearer", response.getHeader("WWW-Authenticate"));
		}
		verify(provisioning, never()).getTenants();
	}

	@Test
	public void shouldAnswerOnlyAsTheRootTenant() throws Exception {
		TenantContext.set("a");
		assertEquals(404, call(servlet(), "GET", "/tenants", null, "Bearer " + TOKEN).getStatus());
		verify(provisioning, never()).getTenants();
	}

	@Test
	public void shouldCreateAndListTenants() throws Exception {
		when(provisioning.createTenant("c", "Clinic C")).thenReturn(new Tenant("c", "Clinic C"));
		when(provisioning.getTenants()).thenReturn(List.of(new Tenant("c", "Clinic C")));

		MockHttpServletResponse created = call(servlet(), "POST", "/tenants", "{\"id\":\"c\",\"name\":\"Clinic C\"}",
		    "Bearer " + TOKEN);
		MockHttpServletResponse listed = call(servlet(), "GET", "/tenants", null, "Bearer " + TOKEN);

		assertEquals(201, created.getStatus());
		assertTrue(created.getContentAsString().contains("\"id\":\"c\""));
		assertEquals(200, listed.getStatus());
		assertTrue(listed.getContentAsString().contains("\"name\":\"Clinic C\""));
	}

	@Test
	public void shouldCreateOneUserInTheNamedTenant() throws Exception {
		NewUser maria = new NewUser("maria", "Mariapass1", "Maria", "Souza", "F", List.of("Provider"));
		when(provisioning.createUser("c", maria)).thenReturn("uuid-1");

		MockHttpServletResponse response = call(servlet(), "POST", "/tenants/c/users",
		    "{\"username\":\"maria\",\"password\":\"Mariapass1\",\"givenName\":\"Maria\",\"familyName\":\"Souza\","
		            + "\"gender\":\"F\",\"roles\":[\"Provider\"]}",
		    "Bearer " + TOKEN);

		assertEquals(201, response.getStatus());
		assertEquals("{\"uuid\":\"uuid-1\"}", response.getContentAsString());
	}

	@Test
	public void shouldMapRefusalsToClientErrorsWithoutEchoingTheBody() throws Exception {
		when(provisioning.createTenant("system", "x")).thenThrow(new IllegalArgumentException("Invalid tenant id"));
		when(provisioning.createTenant("c", "x")).thenThrow(new IllegalStateException("Tenant already exists: c"));
		when(provisioning.createUser(anyString(), any())).thenThrow(new DAOException("Username maria is in use"));

		assertEquals(400, post("/tenants", "{\"id\":\"system\",\"name\":\"x\"}").getStatus());
		assertEquals(409, post("/tenants", "{\"id\":\"c\",\"name\":\"x\"}").getStatus());
		assertEquals(400, post("/tenants/c/users", "{\"username\":\"maria\",\"password\":\"Mariapass1\"}").getStatus());
		MockHttpServletResponse malformed = post("/tenants/c/users", "{\"password\":\"Secret-pw-1\",");
		assertEquals(400, malformed.getStatus());
		assertFalse(malformed.getContentAsString().contains("Secret-pw-1"));
		assertEquals(404, post("/tenants/c/other", "{}").getStatus());
	}

	private TenantOperatorServlet servlet() {
		return new TenantOperatorServlet(() -> TOKEN, provisioning);
	}

	private MockHttpServletResponse post(String path, String body) throws Exception {
		return call(servlet(), "POST", path, body, "Bearer " + TOKEN);
	}

	private static MockHttpServletResponse call(TenantOperatorServlet servlet, String method, String path, String body,
	        String authorization) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest(method, "/openmrs/tenancy" + path);
		request.setServletPath("/tenancy");
		request.setPathInfo(path);
		if (authorization != null) {
			request.addHeader("Authorization", authorization);
		}
		if (body != null) {
			request.setContent(body.getBytes(StandardCharsets.UTF_8));
			request.setContentType("application/json");
		}
		MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(request, response);
		return response;
	}
}

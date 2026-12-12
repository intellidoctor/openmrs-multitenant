/**
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.web.filter;

import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openmrs.tenancy.TenantContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class TenantFilterTest {

	private final TenantFilter filter = new TenantFilter(tenant -> !"gone".equals(tenant));

	/**
	 * Runs the filter and returns the tenant seen inside the chain, or null if the chain did not run.
	 */
	private String run(String host, String servletPath, MockHttpServletResponse response) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/openmrs" + servletPath);
		request.setServerName(host);
		request.setServletPath(servletPath);
		AtomicReference<String> seen = new AtomicReference<>();
		FilterChain chain = (req, res) -> seen.set(TenantContext.get());
		filter.doFilter(request, response, chain);
		return seen.get();
	}

	@Test
	public void shouldBindTenantFromFirstHostLabel() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		assertEquals("a", run("a.example.org", "/ws/rest/v1/patient", response));
		assertEquals(200, response.getStatus());
	}

	@ParameterizedTest
	@ValueSource(strings = { "localhost", "127.0.0.1", "10.0.0.5", "system.example.org", "SYSTEM.example.org",
	        "1x.example.org", ".example.org", "a_b.example.org" })
	public void shouldReturnNotFoundAndNeverRunAsRootForHostWithoutTenant(String host) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		assertNull(run(host, "/ws/rest/v1/patient", response));
		assertEquals(404, response.getStatus());
	}

	@Test
	public void shouldReturnNotFoundAndNotRunTheChainForAnUnknownOrDisabledTenant() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		assertNull(run("gone.example.org", "/ws/rest/v1/patient", response));
		assertEquals(404, response.getStatus());
	}

	@Test
	public void shouldLetHealthChecksThroughAsRootForAnUnknownTenant() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		assertEquals(TenantContext.SYSTEM, run("gone.example.org", "/health/alive", response));
		assertEquals(200, response.getStatus());
	}

	@ParameterizedTest
	@ValueSource(strings = { "/health/alive", "/health/started" })
	public void shouldLetHealthChecksThroughOnHostWithoutTenant(String path) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		assertEquals(TenantContext.SYSTEM, run("localhost", path, response));
		assertEquals(200, response.getStatus());
	}

	@Test
	public void shouldLetTheOperatorApiThroughAsRootOnHostWithoutTenant() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		assertEquals(TenantContext.SYSTEM, run("localhost", "/tenancy", response));
		assertEquals(200, response.getStatus());
	}

	@Test
	public void shouldRunTheOperatorApiAsTheTenantOnATenantHost() throws Exception {
		assertEquals("a", run("a.example.org", "/tenancy", new MockHttpServletResponse()));
	}

	@Test
	public void shouldReturnNotFoundForOtherHealthLikePathOnHostWithoutTenant() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		assertNull(run("localhost", "/health/alive/x", response));
		assertEquals(404, response.getStatus());
	}

	@Test
	public void shouldClearTenantAfterRequest() throws Exception {
		run("a.example.org", "/ws/rest/v1/patient", new MockHttpServletResponse());
		assertEquals(TenantContext.SYSTEM, TenantContext.get());
	}
}

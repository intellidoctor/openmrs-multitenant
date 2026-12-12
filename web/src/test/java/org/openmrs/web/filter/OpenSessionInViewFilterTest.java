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

import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.servlet.FilterChain;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.tenancy.TenantContext;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.orm.jpa.hibernate.SessionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.StaticWebApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The second-level cache keys rows by the session's tenant and serves hits without the tenant
 * filter, so a request must never run with a session of another tenant.
 */
public class OpenSessionInViewFilterTest {

	private final SessionFactory sessionFactory = mock(SessionFactory.class);

	private final OpenSessionInViewFilter filter = new OpenSessionInViewFilter();

	@BeforeEach
	public void setUp() throws Exception {
		MockServletContext servletContext = new MockServletContext();
		StaticWebApplicationContext context = new StaticWebApplicationContext();
		context.setServletContext(servletContext);
		context.getBeanFactory().registerSingleton("sessionFactory", sessionFactory);
		context.refresh();
		servletContext.setAttribute(WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, context);
		filter.init(new MockFilterConfig(servletContext));
	}

	@AfterEach
	public void tearDown() {
		TenantContext.clear();
		if (TransactionSynchronizationManager.hasResource(sessionFactory)) {
			TransactionSynchronizationManager.unbindResource(sessionFactory);
		}
	}

	@Test
	public void doFilter_shouldRunTheRequestWithASessionOpenedForItsTenant() throws Exception {
		Session session = sessionOf("a");
		when(sessionFactory.openSession()).thenReturn(session);
		TenantContext.set("a");
		MockHttpServletResponse response = new MockHttpServletResponse();

		assertTrue(run(response));
		assertEquals(200, response.getStatus());
		verify(session).close();
	}

	@Test
	public void doFilter_shouldRefuseANewSessionOfAnotherTenant() throws Exception {
		Session session = sessionOf("system");
		when(sessionFactory.openSession()).thenReturn(session);
		TenantContext.set("a");
		MockHttpServletResponse response = new MockHttpServletResponse();

		assertFalse(run(response));
		assertEquals(500, response.getStatus());
		verify(session).close();
		assertFalse(TransactionSynchronizationManager.hasResource(sessionFactory));
	}

	@Test
	public void doFilter_shouldRefuseABoundSessionOfAnotherTenant() throws Exception {
		TransactionSynchronizationManager.bindResource(sessionFactory, new SessionHolder(sessionOf("b")));
		TenantContext.set("a");
		MockHttpServletResponse response = new MockHttpServletResponse();

		assertFalse(run(response));
		assertEquals(500, response.getStatus());
	}

	@Test
	public void doFilter_shouldRunWithABoundSessionOfTheSameTenant() throws Exception {
		TransactionSynchronizationManager.bindResource(sessionFactory, new SessionHolder(sessionOf("a")));
		TenantContext.set("a");
		MockHttpServletResponse response = new MockHttpServletResponse();

		assertTrue(run(response));
		assertEquals(200, response.getStatus());
	}

	private Session sessionOf(String tenant) {
		Session session = mock(Session.class);
		when(session.getTenantIdentifierValue()).thenReturn(tenant);
		return session;
	}

	/**
	 * @return whether the filter let the request through to the chain
	 */
	private boolean run(MockHttpServletResponse response) throws Exception {
		AtomicBoolean ran = new AtomicBoolean();
		FilterChain chain = (req, res) -> ran.set(true);
		filter.doFilter(new MockHttpServletRequest("GET", "/openmrs/ws/rest/v1/session"), response, chain);
		return ran.get();
	}
}

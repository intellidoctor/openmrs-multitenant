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

import java.io.IOException;
import java.util.Set;
import java.util.function.Predicate;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.openmrs.tenancy.TenantContext;
import org.openmrs.tenancy.TenantProvisioning;
import org.openmrs.tenancy.TenantRegistry;
import org.openmrs.web.Listener;
import org.springframework.web.context.support.WebApplicationContextUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * PoC: binds each request to a tenant taken from the first label of the Host header
 * ({@code a.example.org} is tenant {@code a}). The root tenant is never reachable over HTTP: a host
 * without a valid tenant label (an IP address, {@code localhost}, {@code system.example.org}) gets
 * 404, except for the health check paths, which read no data and trigger the automatic install, and
 * the tenant operator API under {@code /tenancy}, which requires its own bearer token. An HTTP
 * session is pinned to the tenant that created it, so a session cookie replayed on another tenant's
 * host is discarded. Once OpenMRS has started, a host whose tenant is not in the tenant registry,
 * or is disabled there, is treated like a host without a tenant.
 */
public class TenantFilter extends OncePerRequestFilter {

	static final String SESSION_TENANT = "org.openmrs.tenancy.tenant";

	private static final Set<String> HEALTH_PATHS = Set.of("/health/alive", "/health/started");

	/** The tenant operator API, which authorizes its requests itself, with a bearer token */
	private static final String OPERATOR_PATH = "/tenancy";

	private final Predicate<String> activeTenant;

	public TenantFilter() {
		this.activeTenant = this::isActiveInRegistry;
	}

	/**
	 * @param activeTenant tells whether a tenant exists and is enabled
	 */
	TenantFilter(Predicate<String> activeTenant) {
		this.activeTenant = activeTenant;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
	        throws ServletException, IOException {
		String tenant = tenantFromHost(request.getServerName());
		if (tenant != null && !activeTenant.test(tenant)) {
			tenant = null;
		}
		if (tenant == null) {
			if (HEALTH_PATHS.contains(request.getServletPath()) || OPERATOR_PATH.equals(request.getServletPath())) {
				chain.doFilter(request, response);
			} else {
				// setStatus, not sendError: an error dispatch would bypass this filter
				response.setStatus(HttpServletResponse.SC_NOT_FOUND);
			}
			return;
		}
		HttpSession session = request.getSession(false);
		if (session != null) {
			Object pinned = session.getAttribute(SESSION_TENANT);
			if (pinned != null && !pinned.equals(tenant)) {
				session.invalidate();
			}
		}
		TenantContext.set(tenant);
		try {
			chain.doFilter(request, response);
		} finally {
			HttpSession after = request.getSession(false);
			if (after != null) {
				try {
					if (after.getAttribute(SESSION_TENANT) == null) {
						after.setAttribute(SESSION_TENANT, tenant);
					}
				} catch (IllegalStateException invalidated) {
					// session was invalidated during the request (logout): nothing to pin
				}
			}
			TenantContext.clear();
		}
	}

	/**
	 * Until OpenMRS has started there is no database to ask, and only the startup pages are served, so
	 * every tenant is let through to them.
	 */
	private boolean isActiveInRegistry(String tenant) {
		if (!Listener.isOpenmrsStarted()) {
			return true;
		}
		return WebApplicationContextUtils.getRequiredWebApplicationContext(getServletContext()).getBean(TenantRegistry.class)
		        .isActive(tenant);
	}

	/**
	 * @return the tenant named by the host's first label, or {@code null} when the host names no valid
	 *         tenant; never {@link TenantContext#SYSTEM}
	 */
	static String tenantFromHost(String host) {
		if (host == null) {
			return null;
		}
		String lower = host.toLowerCase();
		int dot = lower.indexOf('.');
		if (dot <= 0) {
			return null;
		}
		String label = lower.substring(0, dot);
		if (!TenantProvisioning.isValidTenantId(label)) {
			return null;
		}
		return label;
	}
}

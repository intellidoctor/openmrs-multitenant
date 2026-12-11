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
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.openmrs.tenancy.TenantContext;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * PoC: binds each request to a tenant taken from the first label of the Host header
 * ({@code a.example.org} is tenant {@code a}). The root tenant is never reachable over HTTP: a host
 * without a valid tenant label (an IP address, {@code localhost}, {@code system.example.org}) gets
 * 404, except for the health check paths, which read no data and trigger the automatic install. An
 * HTTP session is pinned to the tenant that created it, so a session cookie replayed on another
 * tenant's host is discarded.
 */
public class TenantFilter extends OncePerRequestFilter {

	static final String SESSION_TENANT = "org.openmrs.tenancy.tenant";

	private static final Pattern TENANT_LABEL = Pattern.compile("[a-z][a-z0-9-]{0,62}");

	private static final Set<String> HEALTH_PATHS = Set.of("/health/alive", "/health/started");

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
	        throws ServletException, IOException {
		String tenant = tenantFromHost(request.getServerName());
		if (tenant == null) {
			if (HEALTH_PATHS.contains(request.getServletPath())) {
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
		if (!TENANT_LABEL.matcher(label).matches() || TenantContext.SYSTEM.equals(label)) {
			return null;
		}
		return label;
	}
}

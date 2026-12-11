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
 * ({@code a.example.org} is tenant {@code a}). Hosts without a tenant label (an IP address,
 * {@code localhost}) run as the root tenant. An HTTP session is pinned to the tenant that created
 * it, so a session cookie replayed on another tenant's host is discarded.
 */
public class TenantFilter extends OncePerRequestFilter {

	static final String SESSION_TENANT = "org.openmrs.tenancy.tenant";

	private static final Pattern TENANT_LABEL = Pattern.compile("[a-z][a-z0-9-]{0,62}");

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
	        throws ServletException, IOException {
		String tenant = tenantFromHost(request.getServerName());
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

	static String tenantFromHost(String host) {
		if (host == null) {
			return TenantContext.SYSTEM;
		}
		String lower = host.toLowerCase();
		int dot = lower.indexOf('.');
		if (dot <= 0) {
			return TenantContext.SYSTEM;
		}
		String label = lower.substring(0, dot);
		if (!TENANT_LABEL.matcher(label).matches() || TenantContext.SYSTEM.equals(label)) {
			return TenantContext.SYSTEM;
		}
		return label;
	}
}
